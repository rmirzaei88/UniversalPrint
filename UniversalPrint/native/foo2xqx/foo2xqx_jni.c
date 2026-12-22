#include <jni.h>
#include <stdio.h>
#include <stdlib.h>
#include <setjmp.h>
#include <pthread.h>
#include <unistd.h>
#include <fcntl.h>
#include <string.h>
#include <getopt.h>

extern int foo2xqx_main(int argc, char **argv);
extern void foo2xqx_reset(void);
static jmp_buf xqx_exit_env;
static pthread_mutex_t xqx_mutex = PTHREAD_MUTEX_INITIALIZER;
static volatile int xqx_exit_code = 0;

void foo2xqx_exit(int code) { xqx_exit_code = code; longjmp(xqx_exit_env, 1); }

JNIEXPORT jint JNICALL
Java_com_universalprint_app_Foo2xqxEngine_nativeConvert(
        JNIEnv *env, jobject thiz, jstring input_path, jstring output_path,
        jint width, jint height) {
    (void) thiz;
    if (!input_path || !output_path || width <= 0 || height <= 0) return -10;
    const char *input=(*env)->GetStringUTFChars(env,input_path,NULL);
    const char *output=(*env)->GetStringUTFChars(env,output_path,NULL);
    if (!input || !output) {
        if(input) (*env)->ReleaseStringUTFChars(env,input_path,input);
        if(output) (*env)->ReleaseStringUTFChars(env,output_path,output);
        return -11;
    }
    pthread_mutex_lock(&xqx_mutex);
    int in_fd=open(input,O_RDONLY), out_fd=open(output,O_WRONLY|O_CREAT|O_TRUNC,0600);
    int saved_in=dup(STDIN_FILENO), saved_out=dup(STDOUT_FILENO);
    int ri=0,ro=0,result=-12;
    if(in_fd>=0 && out_fd>=0 && saved_in>=0 && saved_out>=0 && dup2(in_fd,STDIN_FILENO)>=0) {
        ri=1;
        if(dup2(out_fd,STDOUT_FILENO)>=0) {
            ro=1; clearerr(stdin); clearerr(stdout); optind=1; opterr=0;
            foo2xqx_reset();
            char size_arg[64]; snprintf(size_arg,sizeof(size_arg),"%dx%d",(int)width,(int)height);
            char *argv[]={"foo2xqx","-g",size_arg,"-r","1200x600","-p","9","-L","0",NULL};
            xqx_exit_code=0;
            if(setjmp(xqx_exit_env)==0) { (void)foo2xqx_main(9,argv); result=0; }
            else result=xqx_exit_code;
            fflush(stdout); fflush(stderr);
            if(result==0 && lseek(out_fd,0,SEEK_END)<=0) result=-13;
        }
    }
    if(ro) { fflush(stdout); dup2(saved_out,STDOUT_FILENO); clearerr(stdout); }
    if(ri) { dup2(saved_in,STDIN_FILENO); clearerr(stdin); }
    if(saved_in>=0) close(saved_in); if(saved_out>=0) close(saved_out);
    if(in_fd>=0) close(in_fd); if(out_fd>=0) close(out_fd);
    pthread_mutex_unlock(&xqx_mutex);
    (*env)->ReleaseStringUTFChars(env,input_path,input);
    (*env)->ReleaseStringUTFChars(env,output_path,output);
    return result;
}
