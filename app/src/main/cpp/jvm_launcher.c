/*
 * MineHost JVM launcher.
 *
 * Android 10+ forbids executing a JVM binary from the app's writable data
 * directory. Instead we load the Android OpenJDK runtime (bionic build) as a
 * shared library, create a HotSpot VM in this process, and call the server's
 * main class through JNI. stdin/stdout/stderr are redirected to pipes by the
 * Kotlin service before this code runs.
 *
 * The runtime is provided by AngelAuraMC's angelauramc-openjdk-build, which is
 * based on the PojavLauncher mobile OpenJDK work. See NOTICE.md.
 */
#include <android/api-level.h>
#include <android/log.h>
#include <dirent.h>
#include <dlfcn.h>
#include <errno.h>
#include <fcntl.h>
#include <jni.h>
#include <pthread.h>
#include <stdbool.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/stat.h>
#include <unistd.h>

#ifndef M_BIONIC_SET_HEAP_TAGGING_LEVEL
#define M_BIONIC_SET_HEAP_TAGGING_LEVEL (-108)
#endif
#ifndef M_HEAP_TAGGING_LEVEL_NONE
#define M_HEAP_TAGGING_LEVEL_NONE 0
#endif
#define M_SET_HEAP_TAGGING_LEVEL_OPCODE 8

#define TAG "MineHostJvm"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, TAG, __VA_ARGS__)
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, TAG, __VA_ARGS__)

typedef jint (*CreateVmFn)(JavaVM **, void **, void *);

typedef struct {
    JavaVM *app_vm;
    char *libjvm;
    char *java_home;
    char *main_class;
    char *init_log;
    char **options;
    int option_count;
    char **args;
    int arg_count;
    jboolean wait_for_threads;
    jint java_major;
} Launch;

static JavaVM *g_app_vm = NULL;
static jobject g_callback = NULL;
static jmethodID g_callback_method = NULL;

static void disable_heap_tagging(void) {
    void *libc = dlopen("libc.so", RTLD_LAZY);
    if (libc == NULL) return;
    if (android_get_device_api_level() >= 31) {
        int (*mallopt_fn)(int, int) = (int (*)(int, int)) dlsym(libc, "mallopt");
        if (mallopt_fn != NULL) {
            int rc = mallopt_fn(M_BIONIC_SET_HEAP_TAGGING_LEVEL, M_HEAP_TAGGING_LEVEL_NONE);
            LOGI("heap tagging mallopt rc=%d", rc);
        }
    } else {
        bool (*android_mallopt_fn)(int, void *, size_t) =
                (bool (*)(int, void *, size_t)) dlsym(libc, "android_mallopt");
        if (android_mallopt_fn != NULL) {
            int level = M_HEAP_TAGGING_LEVEL_NONE;
            android_mallopt_fn(M_SET_HEAP_TAGGING_LEVEL_OPCODE, &level, sizeof(level));
            LOGI("heap tagging android_mallopt");
        }
    }
}

static char *copy_jstring(JNIEnv *env, jstring value) {
    if (value == NULL) return NULL;
    const char *chars = (*env)->GetStringUTFChars(env, value, NULL);
    if (chars == NULL) return NULL;
    char *copy = strdup(chars);
    (*env)->ReleaseStringUTFChars(env, value, chars);
    return copy;
}

static char **copy_jarray(JNIEnv *env, jobjectArray array, int *count) {
    *count = array == NULL ? 0 : (int) (*env)->GetArrayLength(env, array);
    if (*count == 0) return NULL;
    char **copy = calloc((size_t) *count, sizeof(char *));
    if (copy == NULL) {
        *count = 0;
        return NULL;
    }
    for (int i = 0; i < *count; i++) {
        jstring item = (jstring) (*env)->GetObjectArrayElement(env, array, i);
        copy[i] = copy_jstring(env, item);
        if (item != NULL) (*env)->DeleteLocalRef(env, item);
    }
    return copy;
}

static void launch_free(Launch *launch) {
    if (launch == NULL) return;
    free(launch->libjvm);
    free(launch->java_home);
    free(launch->main_class);
    free(launch->init_log);
    for (int i = 0; i < launch->option_count; i++) free(launch->options[i]);
    free(launch->options);
    for (int i = 0; i < launch->arg_count; i++) free(launch->args[i]);
    free(launch->args);
    free(launch);
}

static void notify_exit(JavaVM *vm, jint code, jboolean failed) {
    JNIEnv *env = NULL;
    JavaVMAttachArgs args = {JNI_VERSION_1_6, "MineHostExit", NULL};
    if ((*vm)->AttachCurrentThread(vm, &env, &args) != JNI_OK || env == NULL) return;
    if (g_callback != NULL && g_callback_method != NULL) {
        (*env)->CallStaticVoidMethod(env, (jclass) g_callback, g_callback_method, code, failed);
        if ((*env)->ExceptionCheck(env)) (*env)->ExceptionClear(env);
    }
    (*vm)->DetachCurrentThread(vm);
}

static void fail(Launch *launch, jint code) {
    notify_exit(launch->app_vm, code, JNI_TRUE);
    launch_free(launch);
}

static char *internal_name(const char *binary_name) {
    if (binary_name == NULL) return NULL;
    char *name = strdup(binary_name);
    if (name == NULL) return NULL;
    for (char *p = name; *p != '\0'; p++) {
        if (*p == '.') *p = '/';
    }
    return name;
}

static bool skip_library(const char *name) {
    static const char *const skipped[] = {
            "libjsig.so", "libawt.so", "libawt_headless.so", "libjawt.so",
            "libfontmanager.so", "libfreetype.so", "liblcms.so", "libmlib_image.so",
            "libjavajpeg.so",
    };
    for (size_t i = 0; i < sizeof(skipped) / sizeof(skipped[0]); i++) {
        if (strcmp(name, skipped[i]) == 0) return true;
    }
    return false;
}

static int preload_directory(const char *directory) {
    DIR *dir = opendir(directory);
    if (dir == NULL) return 0;

    char **names = NULL;
    int count = 0;
    int capacity = 0;
    struct dirent *entry;
    while ((entry = readdir(dir)) != NULL) {
        size_t length = strlen(entry->d_name);
        if (length < 4 || strcmp(entry->d_name + length - 3, ".so") != 0) continue;
        if (skip_library(entry->d_name)) continue;
        if (count == capacity) {
            capacity = capacity == 0 ? 16 : capacity * 2;
            names = realloc(names, sizeof(char *) * (size_t) capacity);
        }
        names[count++] = strdup(entry->d_name);
    }
    closedir(dir);
    if (count == 0) {
        free(names);
        return 0;
    }

    char *state = calloc((size_t) count, 1);
    int loaded = 0;
    for (int pass = 0; pass < count; pass++) {
        bool progressed = false;
        for (int i = 0; i < count; i++) {
            if (state[i] != 0) continue;
            char path[4096];
            if (snprintf(path, sizeof(path), "%s/%s", directory, names[i]) >= (int) sizeof(path)) {
                state[i] = 2;
                continue;
            }
            if (dlopen(path, RTLD_LAZY | RTLD_GLOBAL) != NULL) {
                state[i] = 1;
                loaded++;
                progressed = true;
            }
        }
        if (!progressed) break;
    }
    for (int i = 0; i < count; i++) free(names[i]);
    free(names);
    free(state);
    LOGI("preloaded %d libraries from %s", loaded, directory);
    return loaded;
}

static void prepare_linker(const Launch *launch) {
    char server_dir[4096];
    char lib_dir[4096];
    snprintf(server_dir, sizeof(server_dir), "%s", launch->libjvm);
    char *slash = strrchr(server_dir, '/');
    if (slash != NULL) *slash = '\0';
    snprintf(lib_dir, sizeof(lib_dir), "%s", server_dir);
    slash = strrchr(lib_dir, '/');
    if (slash != NULL) *slash = '\0';

    const char *old = getenv("LD_LIBRARY_PATH");
    char paths[8192];
    snprintf(paths, sizeof(paths), "%s:%s:%s", server_dir, lib_dir, old == NULL ? "" : old);
    setenv("LD_LIBRARY_PATH", paths, 1);

    void *dl = dlopen("libdl.so", RTLD_LAZY);
    if (dl != NULL) {
        typedef void (*UpdateFn)(const char *);
        UpdateFn update = (UpdateFn) dlsym(dl, "android_update_LD_LIBRARY_PATH");
        if (update == NULL) {
            update = (UpdateFn) dlsym(dl, "__loader_android_update_LD_LIBRARY_PATH");
        }
        if (update != NULL) update(paths);
    }
    preload_directory(lib_dir);
    preload_directory(server_dir);
}

typedef struct {
    int fd;
    int saved_out;
    int saved_err;
} Capture;

static void capture_start(const char *path, Capture *capture) {
    capture->fd = -1;
    capture->saved_out = -1;
    capture->saved_err = -1;
    if (path == NULL || path[0] == '\0') return;
    int fd = open(path, O_WRONLY | O_CREAT | O_TRUNC, 0644);
    if (fd < 0) return;
    capture->fd = fd;
    capture->saved_out = dup(STDOUT_FILENO);
    capture->saved_err = dup(STDERR_FILENO);
    dup2(fd, STDOUT_FILENO);
    dup2(fd, STDERR_FILENO);
}

static void capture_end(Capture *capture) {
    if (capture->fd < 0) return;
    if (capture->saved_out >= 0) {
        dup2(capture->saved_out, STDOUT_FILENO);
        close(capture->saved_out);
    }
    if (capture->saved_err >= 0) {
        dup2(capture->saved_err, STDERR_FILENO);
        close(capture->saved_err);
    }
    close(capture->fd);
    capture->fd = -1;
}

static void *launch_thread(void *opaque) {
    Launch *launch = (Launch *) opaque;
    jint exit_code = 0;
    jboolean failed = JNI_FALSE;

    disable_heap_tagging();
    void *handle = dlopen(launch->libjvm, RTLD_LAZY | RTLD_GLOBAL);
    if (handle == NULL) {
        LOGE("dlopen(%s) failed: %s", launch->libjvm, dlerror());
        fail(launch, -100);
        return NULL;
    }
    CreateVmFn create_vm = (CreateVmFn) dlsym(handle, "JNI_CreateJavaVM");
    if (create_vm == NULL) {
        LOGE("JNI_CreateJavaVM missing: %s", dlerror());
        fail(launch, -101);
        return NULL;
    }

    prepare_linker(launch);

    JavaVM *vm = NULL;
    JNIEnv *env = NULL;
    JavaVMOption *options = calloc(
            (size_t) (launch->option_count > 0 ? launch->option_count : 1),
            sizeof(JavaVMOption));
    for (int i = 0; i < launch->option_count; i++) {
        options[i].optionString = launch->options[i];
        options[i].extraInfo = NULL;
    }
    JavaVMInitArgs vm_args;
    vm_args.version = JNI_VERSION_1_6;
    vm_args.nOptions = launch->option_count;
    vm_args.options = options;
    vm_args.ignoreUnrecognized = JNI_FALSE;

    /*
     * Java 8's libnet closes fd 0 during JNI_OnLoad. Keep a duplicate so the
     * console pipe survives VM creation, then restore it after priming
     * InetAddress (which triggers the one-shot JNI_OnLoad work).
     */
    int saved_stdin = -1;
    if (launch->java_major == 8) {
        saved_stdin = fcntl(STDIN_FILENO, F_DUPFD_CLOEXEC, 3);
    }

    Capture capture;
    capture_start(launch->init_log, &capture);
    jint result = create_vm(&vm, (void **) &env, &vm_args);
    capture_end(&capture);
    free(options);
    if (result != JNI_OK || env == NULL) {
        if (saved_stdin >= 0) close(saved_stdin);
        LOGE("JNI_CreateJavaVM failed rc=%d", result);
        usleep(300 * 1000);
        fail(launch, -102);
        return NULL;
    }

    if (saved_stdin >= 0) {
        jclass inet = (*env)->FindClass(env, "java/net/InetAddress");
        if (inet != NULL) {
            jmethodID loopback = (*env)->GetStaticMethodID(
                    env, inet, "getLoopbackAddress", "()Ljava/net/InetAddress;");
            if (loopback != NULL) {
                jobject address = (*env)->CallStaticObjectMethod(env, inet, loopback);
                if (address != NULL) (*env)->DeleteLocalRef(env, address);
            }
            (*env)->DeleteLocalRef(env, inet);
        }
        if ((*env)->ExceptionCheck(env)) (*env)->ExceptionClear(env);
        int restored;
        do {
            restored = dup2(saved_stdin, STDIN_FILENO);
        } while (restored < 0 && errno == EINTR);
        close(saved_stdin);
        if (restored < 0) {
            fail(launch, -105);
            return NULL;
        }
    }

    char *main_name = internal_name(launch->main_class);
    jclass main_class = (*env)->FindClass(env, main_name != NULL ? main_name : launch->main_class);
    free(main_name);
    if (main_class == NULL) {
        LOGE("FindClass(%s) failed", launch->main_class);
        if ((*env)->ExceptionCheck(env)) (*env)->ExceptionDescribe(env);
        fail(launch, -103);
        return NULL;
    }
    jmethodID main_method = (*env)->GetStaticMethodID(
            env, main_class, "main", "([Ljava/lang/String;)V");
    if (main_method == NULL) {
        LOGE("main(String[]) not found in %s", launch->main_class);
        if ((*env)->ExceptionCheck(env)) (*env)->ExceptionDescribe(env);
        fail(launch, -104);
        return NULL;
    }

    jclass string_class = (*env)->FindClass(env, "java/lang/String");
    jobjectArray arguments = (*env)->NewObjectArray(env, launch->arg_count, string_class, NULL);
    for (int i = 0; i < launch->arg_count; i++) {
        jstring item = (*env)->NewStringUTF(env, launch->args[i]);
        (*env)->SetObjectArrayElement(env, arguments, i, item);
        (*env)->DeleteLocalRef(env, item);
    }

    (*env)->CallStaticVoidMethod(env, main_class, main_method, arguments);
    if ((*env)->ExceptionCheck(env)) {
        failed = JNI_TRUE;
        exit_code = 1;
        (*env)->ExceptionDescribe(env);
        (*env)->ExceptionClear(env);
    }

    if (launch->wait_for_threads) {
        if ((*vm)->DestroyJavaVM(vm) != JNI_OK) {
            LOGI("DestroyJavaVM returned non-OK");
        }
    }
    notify_exit(launch->app_vm, exit_code, failed);
    launch_free(launch);
    return NULL;
}

JNIEXPORT jint JNICALL
Java_com_minehost_mobile_core_jvm_NativeJvm_nativeChdir(
        JNIEnv *env, jclass clazz, jstring path) {
    (void) clazz;
    const char *chars = (*env)->GetStringUTFChars(env, path, NULL);
    if (chars == NULL) return -1;
    int result = chdir(chars);
    (*env)->ReleaseStringUTFChars(env, path, chars);
    return result;
}

JNIEXPORT jint JNICALL
Java_com_minehost_mobile_core_jvm_NativeJvm_nativeStart(
        JNIEnv *env, jclass clazz,
        jstring libjvm, jstring java_home, jstring main_class, jstring init_log,
        jobjectArray options, jobjectArray arguments,
        jboolean wait_for_threads, jint java_major) {
    (void) clazz;
    JavaVM *app_vm = NULL;
    if ((*env)->GetJavaVM(env, &app_vm) != JNI_OK || app_vm == NULL) return -1;
    g_app_vm = app_vm;

    jclass callback = (*env)->FindClass(env, "com/minehost/mobile/core/jvm/JvmExitCallback");
    if (callback == NULL) {
        (*env)->ExceptionClear(env);
        return -3;
    }
    if (g_callback != NULL) (*env)->DeleteGlobalRef(env, g_callback);
    g_callback = (*env)->NewGlobalRef(env, callback);
    g_callback_method = (*env)->GetStaticMethodID(env, callback, "onExit", "(IZ)V");
    (*env)->DeleteLocalRef(env, callback);
    if (g_callback_method == NULL) {
        (*env)->ExceptionClear(env);
        return -3;
    }

    Launch *launch = calloc(1, sizeof(Launch));
    if (launch == NULL) return -2;
    launch->app_vm = app_vm;
    launch->libjvm = copy_jstring(env, libjvm);
    launch->java_home = copy_jstring(env, java_home);
    launch->main_class = copy_jstring(env, main_class);
    launch->init_log = copy_jstring(env, init_log);
    launch->options = copy_jarray(env, options, &launch->option_count);
    launch->args = copy_jarray(env, arguments, &launch->arg_count);
    launch->wait_for_threads = wait_for_threads;
    launch->java_major = java_major;

    if (launch->libjvm == NULL || launch->java_home == NULL || launch->main_class == NULL) {
        launch_free(launch);
        return -2;
    }
    setenv("JAVA_HOME", launch->java_home, 1);

    pthread_t thread;
    pthread_attr_t attr;
    pthread_attr_init(&attr);
    pthread_attr_setdetachstate(&attr, PTHREAD_CREATE_DETACHED);
    int result = pthread_create(&thread, &attr, launch_thread, launch);
    pthread_attr_destroy(&attr);
    if (result != 0) {
        launch_free(launch);
        return -2;
    }
    return 0;
}
