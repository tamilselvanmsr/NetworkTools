// The phone's own command line: runs a program at the far end of a pseudo terminal. Android offers these to native code only.
#include <errno.h>
#include <fcntl.h>
#include <jni.h>
#include <pty.h>
#include <signal.h>
#include <stdlib.h>
#include <string.h>
#include <sys/ioctl.h>
#include <sys/resource.h>
#include <sys/syscall.h>
#include <sys/wait.h>
#include <termios.h>
#include <unistd.h>

static void release(char **texts) {
    if (texts == NULL) return;
    for (char **text = texts; *text != NULL; text++) free(*text);
    free(texts);
}

/** A list that ends with NULL, or NULL when there is no memory left. */
static char **copy(JNIEnv *env, jobjectArray array) {
    jsize count = (*env)->GetArrayLength(env, array);
    char **texts = calloc((size_t) count + 1, sizeof(char *));
    if (texts == NULL) return NULL;
    for (jsize index = 0; index < count; index++) {
        jstring item = (jstring) (*env)->GetObjectArrayElement(env, array, index);
        const char *text = item == NULL ? NULL : (*env)->GetStringUTFChars(env, item, NULL);
        texts[index] = text == NULL ? NULL : strdup(text);
        if (text != NULL) (*env)->ReleaseStringUTFChars(env, item, text);
        if (item != NULL) (*env)->DeleteLocalRef(env, item);
        if (texts[index] == NULL) {
            release(texts);
            return NULL;
        }
    }
    return texts;
}

/** Returns the process in the upper half and the terminal's near end in the lower half, or an error number below zero. */
JNIEXPORT jlong JNICALL
Java_io_github_tamilselvanmsr_networktools_platform_Pty_start(JNIEnv *env, jobject self, jobjectArray command, jobjectArray environment, jstring folder, jint columns, jint rows) {
    char **words = copy(env, command);
    char **settings = copy(env, environment);
    const char *path = (*env)->GetStringUTFChars(env, folder, NULL);
    jlong result = -ENOMEM;
    if (words != NULL && settings != NULL && path != NULL) {
        struct winsize size = {.ws_row = (unsigned short) rows, .ws_col = (unsigned short) columns};
        struct rlimit limit;
        int last = getrlimit(RLIMIT_NOFILE, &limit) == 0 && limit.rlim_cur < 65536 ? (int) limit.rlim_cur : 65536;
        int near = -1;
        pid_t child = forkpty(&near, NULL, NULL, &size);
        if (child == 0) {
            // Only calls that are safe between fork and exec. The app's other threads do not exist in here.
            sigset_t none;
            sigemptyset(&none);
            sigprocmask(SIG_SETMASK, &none, NULL);
            signal(SIGPIPE, SIG_DFL);
            struct termios modes;
            if (tcgetattr(STDIN_FILENO, &modes) == 0) {
                modes.c_iflag |= IUTF8;
                tcsetattr(STDIN_FILENO, TCSANOW, &modes);
            }
            // The program must not get at files and connections of the app.
            for (int number = 3; number < last; number++) syscall(__NR_close, number);
            if (chdir(path) != 0) (void) chdir("/");
            execve(words[0], words, settings);
            _exit(127);
        }
        if (child < 0) {
            result = -errno;
        } else {
            fcntl(near, F_SETFD, FD_CLOEXEC);
            result = ((jlong) child << 32) | (jlong) near;
        }
    }
    if (path != NULL) (*env)->ReleaseStringUTFChars(env, folder, path);
    release(words);
    release(settings);
    return result;
}

JNIEXPORT void JNICALL
Java_io_github_tamilselvanmsr_networktools_platform_Pty_resize(JNIEnv *env, jobject self, jint terminal, jint columns, jint rows) {
    struct winsize size = {.ws_row = (unsigned short) rows, .ws_col = (unsigned short) columns};
    ioctl(terminal, TIOCSWINSZ, &size);
}

/** Waits for the end of the process and returns what it says about itself. */
JNIEXPORT jint JNICALL
Java_io_github_tamilselvanmsr_networktools_platform_Pty_await(JNIEnv *env, jobject self, jint process) {
    int status = 0;
    while (waitpid(process, &status, 0) < 0) if (errno != EINTR) return -1;
    return WIFEXITED(status) ? WEXITSTATUS(status) : WIFSIGNALED(status) ? 128 + WTERMSIG(status) : -1;
}
