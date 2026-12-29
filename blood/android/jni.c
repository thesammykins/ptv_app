// Connects the Blood planner to `Planner.kt`. Blood owns all of its own memory and lends bytes to
// this file for one call at a time, so nothing here keeps an address after returning.
#include <fcntl.h>
#include <jni.h>
#include <stddef.h>
#include <stdint.h>
#include <stdio.h>
#include <sys/mman.h>
#include <sys/stat.h>
#include <unistd.h>

int32_t ptvandroid_run(const uint8_t *pack, size_t size);
int32_t ptvandroid_glance(const uint8_t *pack, size_t size);
int32_t ptvandroid_prepare(void);
int32_t blood_thread_enter(void);
void blood_thread_leave(void);
int32_t blood_last_trap_code(void);
const char *blood_last_trap_msg(void);

static jmethodID next_method, hear_method, answer_method;

// The planner's thread, and what it is working on.
static _Thread_local JNIEnv *env;
static _Thread_local jobject planner;
static _Thread_local jbyteArray held;

int64_t ptvbridge_next(void) {
    held = (*env)->CallObjectMethod(env, planner, next_method);
    if ((*env)->ExceptionCheck(env) || held == NULL) return -1;
    return (*env)->GetArrayLength(env, held);
}

int64_t ptvbridge_hear(const uint8_t *url, size_t size) {
    jbyteArray copy = (*env)->NewByteArray(env, (jsize)size);
    if (copy != NULL) {
        (*env)->SetByteArrayRegion(env, copy, 0, (jsize)size, (const jbyte *)url);
        held = (*env)->CallObjectMethod(env, planner, hear_method, copy);
        (*env)->DeleteLocalRef(env, copy);
    }
    // Without live times the timetable still has an answer.
    if ((*env)->ExceptionCheck(env)) {
        (*env)->ExceptionDescribe(env);
        (*env)->ExceptionClear(env);
        return -1;
    }
    return held == NULL ? -1 : (*env)->GetArrayLength(env, held);
}

void ptvbridge_take(uint8_t *into, size_t size) {
    (*env)->GetByteArrayRegion(env, held, 0, (jsize)size, (jbyte *)into);
    (*env)->DeleteLocalRef(env, held);
    held = NULL;
}

int32_t ptvbridge_answer(const uint8_t *text, size_t size) {
    jbyteArray copy = (*env)->NewByteArray(env, (jsize)size);
    if (copy == NULL) return -1;
    (*env)->SetByteArrayRegion(env, copy, 0, (jsize)size, (const jbyte *)text);
    (*env)->CallVoidMethod(env, planner, answer_method, copy);
    (*env)->DeleteLocalRef(env, copy);
    return (*env)->ExceptionCheck(env) ? -1 : 0;
}

static void fail(JNIEnv *e, const char *why) {
    if ((*e)->ExceptionCheck(e)) return;
    jclass type = (*e)->FindClass(e, "java/lang/IllegalStateException");
    if (type != NULL) (*e)->ThrowNew(e, type, why);
}

// Runs one of the three exports on this thread. Without a timetable it's the one that makes one.
static jint serve(JNIEnv *e, jobject self, int32_t (*reads)(const uint8_t *, size_t), const uint8_t *pack, size_t size) {
    env = e;
    planner = self;
    if (blood_thread_enter() != 0) {
        fail(e, "the planner can't start");
        return 0;
    }
    int32_t ended = reads != NULL ? reads(pack, size) : ptvandroid_prepare();
    if (ended == 0) {
        char why[256];
        const char *trap = blood_last_trap_msg();
        snprintf(why, sizeof why, "the planner stopped: %s (%d)", trap ? trap : "no reason", blood_last_trap_code());
        fail(e, why);
    }
    blood_thread_leave();
    return ended;
}

static jint prepare(JNIEnv *e, jobject self) { return serve(e, self, NULL, NULL, 0); }

static jint read_pack(JNIEnv *e, jobject self, jstring path, int32_t (*reads)(const uint8_t *, size_t)) {
    const char *name = (*e)->GetStringUTFChars(e, path, NULL);
    if (name == NULL) return 0;
    int file = open(name, O_RDONLY | O_CLOEXEC);
    (*e)->ReleaseStringUTFChars(e, path, name);
    struct stat about;
    if (file < 0 || fstat(file, &about) != 0 || about.st_size == 0) {
        if (file >= 0) close(file);
        fail(e, "the timetable can't be opened");
        return 0;
    }
    void *pack = mmap(NULL, (size_t)about.st_size, PROT_READ, MAP_PRIVATE, file, 0);
    close(file);
    if (pack == MAP_FAILED) {
        fail(e, "there isn't room for the timetable");
        return 0;
    }
    jint ended = serve(e, self, reads, pack, (size_t)about.st_size);
    munmap(pack, (size_t)about.st_size);
    return ended;
}

static jint run(JNIEnv *e, jobject self, jstring path) { return read_pack(e, self, path, ptvandroid_run); }

static jint glance(JNIEnv *e, jobject self, jstring path) { return read_pack(e, self, path, ptvandroid_glance); }

int32_t ptvandroid_load(uint64_t from) {
    JavaVM *vm = (JavaVM *)(uintptr_t)from;
    JNIEnv *e;
    if ((*vm)->GetEnv(vm, (void **)&e, JNI_VERSION_1_6) != JNI_OK) return JNI_ERR;
    jclass type = (*e)->FindClass(e, "com/sammykins/ptv/planner/NativePlanner");
    if (type == NULL) return JNI_ERR;
    next_method = (*e)->GetMethodID(e, type, "next", "()[B");
    hear_method = (*e)->GetMethodID(e, type, "hear", "([B)[B");
    answer_method = (*e)->GetMethodID(e, type, "answer", "([B)V");
    if (next_method == NULL || hear_method == NULL || answer_method == NULL) return JNI_ERR;
    const JNINativeMethod natives[] = {{"run", "(Ljava/lang/String;)I", (void *)run}, {"look", "(Ljava/lang/String;)I", (void *)glance}, {"prepare", "()I", (void *)prepare}};
    if ((*e)->RegisterNatives(e, type, natives, 3) != JNI_OK) return JNI_ERR;
    return JNI_VERSION_1_6;
}
