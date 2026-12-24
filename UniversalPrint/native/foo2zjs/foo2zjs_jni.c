#include <jni.h>
#include <stdio.h>
#include <stdlib.h>
#include <setjmp.h>
#include <pthread.h>
#include <unistd.h>
#include <fcntl.h>
#include <string.h>

extern int foo2zjs_main(int argc, char **argv);
extern void foo2zjs_reset(void);
static jmp_buf exit_env;
static pthread_mutex_t engine_mutex = PTHREAD_MUTEX_INITIALIZER;
static volatile int engine_exit_code = 0;

void foo2zjs_exit(int code) {
    engine_exit_code = code;
    longjmp(exit_env, 1);
}

JNIEXPORT jint JNICALL
Java_com_universalprint_app_Foo2zjsEngine_nativeConvert(
        JNIEnv *env, jobject thiz, jstring input_path, jstring output_path,
        jint width, jint height, jstring model_option) {
    (void) thiz;
    if (input_path == NULL || output_path == NULL || model_option == NULL || width <= 0 || height <= 0)
        return -10;

    const char *input = (*env)->GetStringUTFChars(env, input_path, NULL);
    const char *output = (*env)->GetStringUTFChars(env, output_path, NULL);
    const char *model = (*env)->GetStringUTFChars(env, model_option, NULL);
    if (input == NULL || output == NULL || model == NULL) {
        if (input) (*env)->ReleaseStringUTFChars(env, input_path, input);
        if (output) (*env)->ReleaseStringUTFChars(env, output_path, output);
        if (model) (*env)->ReleaseStringUTFChars(env, model_option, model);
        return -11;
    }

    pthread_mutex_lock(&engine_mutex);
    int in_fd = open(input, O_RDONLY);
    int out_fd = open(output, O_WRONLY | O_CREAT | O_TRUNC, 0600);
    int saved_in = dup(STDIN_FILENO);
    int saved_out = dup(STDOUT_FILENO);
    int redirected_in = 0;
    int redirected_out = 0;
    int result = -12;

    if (in_fd >= 0 && out_fd >= 0 && saved_in >= 0 && saved_out >= 0) {
        if (dup2(in_fd, STDIN_FILENO) >= 0) {
            redirected_in = 1;
            if (dup2(out_fd, STDOUT_FILENO) >= 0) {
                redirected_out = 1;
                clearerr(stdin);
                clearerr(stdout);
                optind = 1;
                opterr = 0;
                foo2zjs_reset();
                char size_arg[64];
                snprintf(size_arg, sizeof(size_arg), "%dx%d", (int)width, (int)height);
                if (strcmp(model, "-z0") != 0 && strcmp(model, "-z1") != 0 && strcmp(model, "-z2") != 0 && strcmp(model, "-z3") != 0) {
                    result = -14;
                } else {
                char *argv[] = {"foo2zjs", "-P", (char *)model, "-L0", "-r600x600", "-g", size_arg, NULL};
                engine_exit_code = 0;
                if (setjmp(exit_env) == 0) {
                    (void) foo2zjs_main(7, argv);
                    result = 0;
                } else {
                    result = engine_exit_code;
                }
                fflush(stdout);
                fflush(stderr);
                if (result == 0 && lseek(out_fd, 0, SEEK_END) <= 0) result = -13;
                }
            }
        }
    }

    if (redirected_out) {
        fflush(stdout);
        dup2(saved_out, STDOUT_FILENO);
        clearerr(stdout);
    }
    if (redirected_in) {
        dup2(saved_in, STDIN_FILENO);
        clearerr(stdin);
    }
    if (saved_in >= 0) close(saved_in);
    if (saved_out >= 0) close(saved_out);
    if (in_fd >= 0) close(in_fd);
    if (out_fd >= 0) close(out_fd);
    pthread_mutex_unlock(&engine_mutex);

    (*env)->ReleaseStringUTFChars(env, input_path, input);
    (*env)->ReleaseStringUTFChars(env, output_path, output);
    (*env)->ReleaseStringUTFChars(env, model_option, model);
    return result;
}
