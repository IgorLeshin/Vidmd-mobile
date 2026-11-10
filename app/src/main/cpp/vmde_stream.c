/*
 * mpv C plugin: the "vmde://<fd>" stream protocol for protected (.vmde) files.
 *
 * Why this exists: handing mpv the proxy descriptor directly ("fdclose://<fd>") makes FFmpeg's
 * mov demuxer see a URL it can't classify as a local file. ff_configure_buffers_for_index() then
 * grows its read buffer to ~16 MiB, and every jump between the audio and video regions of a
 * non-interleaved MP4 (dozens per second) re-reads all 16 MiB. A plain path ("file") skips that
 * logic. The desktop hit the same thing with its stream_cb and fixed it the same way as here:
 * answer each read with at most READ_CHUNK bytes. FFmpeg accepts short reads, so its big buffer
 * is never filled in one go and a jump costs only what is actually used.
 *
 * Decryption is NOT done here: the fd is the existing AppFuse proxy descriptor
 * (VmdeProxyFd.kt), whose reads are decrypted in memory by the app. This file only forwards
 * reads — nothing is cached, nothing touches the disk.
 *
 * Loaded by mpv as a C plugin (`scripts=<path to this .so>`); mpv calls mpv_open_cplugin() on a
 * thread of its own. The fd in the URL is owned by the stream from open_fn on and closed in
 * close_fn (the same ownership rule as mpv's fdclose://).
 *
 * Only descriptors the app handed out are accepted: the app (VmdeStreamPlugin.kt) loads this
 * same .so with System.loadLibrary — same path, same namespace, so the same instance mpv
 * dlopen()s — and registers each proxy fd before its loadfile. open_fn takes an fd off that list
 * (single use) and refuses any other number, so a "vmde://N" coming from anywhere else (e.g. an
 * entry of a playlist file mpv was asked to play) can't read or close an unrelated descriptor of
 * the app.
 */

#include <errno.h>
#include <jni.h>
#include <pthread.h>
#include <stdint.h>
#include <stdlib.h>
#include <string.h>
#include <sys/stat.h>
#include <unistd.h>

#include "mpv/client.h"
#include "mpv/stream_cb.h"

#define PROTOCOL "vmde"
#define URL_PREFIX PROTOCOL "://"

/* Matches the desktop's cap and the kernel's FUSE request size for AppFuse. */
#define READ_CHUNK (64 * 1024)

/* fds registered by the app and not yet opened by mpv. Tiny: one file plays at a time. */
#define MAX_ALLOWED 16
static pthread_mutex_t allowed_lock = PTHREAD_MUTEX_INITIALIZER;
static int allowed[MAX_ALLOWED];
static int allowed_count;

static void allowed_remove_at(int i)
{
    allowed[i] = allowed[--allowed_count];
}

/* Removes fd from the list; returns 1 if it was there. */
static int take_allowed(int fd)
{
    int found = 0;
    pthread_mutex_lock(&allowed_lock);
    for (int i = 0; i < allowed_count; i++) {
        if (allowed[i] == fd) {
            allowed_remove_at(i);
            found = 1;
            break;
        }
    }
    pthread_mutex_unlock(&allowed_lock);
    return found;
}

__attribute__((visibility("default")))
JNIEXPORT void JNICALL
Java_com_vidmd_mobile_mpv_VmdeStreamPlugin_nativeAllowFd(JNIEnv *env, jclass cls, jint fd)
{
    (void)env;
    (void)cls;
    take_allowed(fd);   /* no duplicates */
    pthread_mutex_lock(&allowed_lock);
    if (allowed_count == MAX_ALLOWED)
        allowed_remove_at(0);   /* stale entries of loads mpv never started — drop one */
    allowed[allowed_count++] = fd;
    pthread_mutex_unlock(&allowed_lock);
}

__attribute__((visibility("default")))
JNIEXPORT void JNICALL
Java_com_vidmd_mobile_mpv_VmdeStreamPlugin_nativeForgetFd(JNIEnv *env, jclass cls, jint fd)
{
    (void)env;
    (void)cls;
    take_allowed(fd);
}

struct vmde_stream {
    int fd;
    int64_t pos;
    int64_t size;
};

static int64_t read_fn(void *cookie, char *buf, uint64_t nbytes)
{
    struct vmde_stream *s = cookie;
    if (s->pos >= s->size)
        return 0;
    size_t n = nbytes > READ_CHUNK ? READ_CHUNK : (size_t)nbytes;
    ssize_t r;
    do {
        r = pread(s->fd, buf, n, (off_t)s->pos);
    } while (r < 0 && errno == EINTR);
    if (r < 0)
        return -1;
    s->pos += r;
    return r;
}

static int64_t seek_fn(void *cookie, int64_t offset)
{
    struct vmde_stream *s = cookie;
    if (offset < 0 || offset > s->size)
        return MPV_ERROR_GENERIC;
    s->pos = offset;
    return offset;
}

static int64_t size_fn(void *cookie)
{
    struct vmde_stream *s = cookie;
    return s->size;
}

static void close_fn(void *cookie)
{
    struct vmde_stream *s = cookie;
    close(s->fd);
    free(s);
}

static int open_fn(void *user_data, char *uri, mpv_stream_cb_info *info)
{
    (void)user_data;
    if (strncmp(uri, URL_PREFIX, strlen(URL_PREFIX)) != 0)
        return MPV_ERROR_LOADING_FAILED;
    const char *begin = uri + strlen(URL_PREFIX);
    char *end = NULL;
    long fd = strtol(begin, &end, 10);
    if (end == begin || *end != '\0' || fd < 0 || fd > INT32_MAX)
        return MPV_ERROR_LOADING_FAILED;
    if (!take_allowed((int)fd))
        return MPV_ERROR_LOADING_FAILED;    /* not ours to open — and not ours to close */

    struct stat st;
    if (fstat((int)fd, &st) != 0) {
        close((int)fd);     /* ours from here on, even when opening fails */
        return MPV_ERROR_LOADING_FAILED;
    }

    struct vmde_stream *s = calloc(1, sizeof(*s));
    if (!s) {
        close((int)fd);
        return MPV_ERROR_NOMEM;
    }
    s->fd = (int)fd;
    s->pos = 0;
    s->size = st.st_size;

    info->cookie = s;
    info->read_fn = read_fn;
    info->seek_fn = seek_fn;
    info->size_fn = size_fn;
    info->close_fn = close_fn;
    return 0;
}

/*
 * Registers the protocol before the first mpv_wait_event() (mpv waits for that call before it
 * starts loading files), then stays alive until mpv shuts down, so the registration never
 * outlives its client handle.
 */
__attribute__((visibility("default")))
int mpv_open_cplugin(mpv_handle *handle)
{
    if (mpv_stream_cb_add_ro(handle, PROTOCOL, NULL, open_fn) < 0)
        return -1;
    for (;;) {
        mpv_event *event = mpv_wait_event(handle, -1);
        if (event->event_id == MPV_EVENT_SHUTDOWN)
            return 0;
    }
}
