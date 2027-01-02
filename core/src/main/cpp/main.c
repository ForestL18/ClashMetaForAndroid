#include <jni.h>
#include <stdint.h>
#include <stddef.h>
#include <stdbool.h>
#include <string.h>

#include "libclash.h"
#include "jni_helper.h"
#include "trace.h"

#include "version.h" // 添加当前编译core版本号变量


static jmethodID m_tun_interface_mark_socket;
static jmethodID m_tun_interface_query_socket_uid;
static jmethodID m_completable_complete;
static jmethodID m_completable_complete_exceptionally;
static jmethodID m_clash_exception;
static jmethodID m_fetch_callback_report;
static jmethodID m_fetch_callback_complete;
static jmethodID m_local_api_response_init;
static jmethodID m_local_api_callback_on_event;
static jmethodID m_local_api_callback_on_closed;
static jmethodID m_open;
static jmethodID m_get_message;
static jclass c_clash_exception;
static jclass c_local_api_response;
static jclass c_content;
static jobject o_unit;

static void throw_clash_exception(JNIEnv *env, const char *message) {
    jstring _message = new_string(message != NULL ? message : "unknown");
    jthrowable _exception = (jthrowable) (*env)->NewObject(
            env,
            c_clash_exception,
            m_clash_exception,
            _message
    );
    (*env)->Throw(env, _exception);
}

JNIEXPORT void JNICALL
Java_com_github_kr328_clash_core_bridge_Bridge_nativeInit(JNIEnv *env, jobject thiz,
                                                          jstring home,
                                                          jstring version_name, jint sdk_version) {
    TRACE_METHOD();

    scoped_string _home = get_string(home);
    scoped_string _version_name = get_string(version_name);
    char * _git_version = make_String(GIT_VERSION);

    coreInit(_home, _version_name, _git_version, sdk_version);
}

JNIEXPORT void JNICALL
Java_com_github_kr328_clash_core_bridge_Bridge_nativeReset(JNIEnv *env, jobject thiz) {
    TRACE_METHOD();

    reset();
}

JNIEXPORT void JNICALL
Java_com_github_kr328_clash_core_bridge_Bridge_nativeForceGc(JNIEnv *env, jobject thiz) {
    TRACE_METHOD();

    forceGc();
}

JNIEXPORT void JNICALL
Java_com_github_kr328_clash_core_bridge_Bridge_nativeNotifyDnsChanged(JNIEnv *env, jobject thiz,
                                                                      jstring dns_list) {
    TRACE_METHOD();

    scoped_string _dns_list = get_string(dns_list);

    notifyDnsChanged(_dns_list);
}

JNIEXPORT void JNICALL
Java_com_github_kr328_clash_core_bridge_Bridge_nativeNotifyTimeZoneChanged(JNIEnv *env, jobject thiz,
                                                                           jstring name, jint offset) {
    TRACE_METHOD();

    scoped_string _name = get_string(name);

    notifyTimeZoneChanged(_name, offset);
}

JNIEXPORT void JNICALL
Java_com_github_kr328_clash_core_bridge_Bridge_nativeNotifyInstalledAppChanged(JNIEnv *env,
                                                                               jobject thiz,
                                                                               jstring uid_list) {
    TRACE_METHOD();

    scoped_string _uid_list = get_string(uid_list);

    notifyInstalledAppsChanged(_uid_list);
}

JNIEXPORT void JNICALL
Java_com_github_kr328_clash_core_bridge_Bridge_nativeStartTun(JNIEnv *env, jobject thiz,
                                                              jint fd,
                                                              jstring stack,
                                                              jstring gateway,
                                                              jstring portal,
                                                              jstring dns,
                                                              jboolean disableIcmpForwarding,
                                                              jobject cb) {
    TRACE_METHOD();

    scoped_string _stack = get_string(stack);
    scoped_string _gateway = get_string(gateway);
    scoped_string _portal = get_string(portal);
    scoped_string _dns = get_string(dns);
    jobject _interface = new_global(cb);

    startTun(fd, _stack, _gateway, _portal, _dns, (bool) disableIcmpForwarding, _interface);
}

JNIEXPORT void JNICALL
Java_com_github_kr328_clash_core_bridge_Bridge_nativeStopTun(JNIEnv *env, jobject thiz) {
    TRACE_METHOD();

    stopTun();
}

JNIEXPORT jstring JNICALL
Java_com_github_kr328_clash_core_bridge_Bridge_nativeStartHttp(JNIEnv *env, jobject thiz,
                                                               jstring listen_at) {
    TRACE_METHOD();

    scoped_string _listen_at = get_string(listen_at);

    scoped_string listened = startHttp(_listen_at);

    if (listened == NULL)
        return NULL;

    return new_string(listened);
}

JNIEXPORT void JNICALL
Java_com_github_kr328_clash_core_bridge_Bridge_nativeStopHttp(JNIEnv *env, jobject thiz) {
    TRACE_METHOD();

    stopHttp();
}

JNIEXPORT void JNICALL
Java_com_github_kr328_clash_core_bridge_Bridge_nativeLoad(JNIEnv *env, jobject thiz,
                                                          jobject completable, jstring path) {
    TRACE_METHOD();

    jobject _completable = new_global(completable);
    scoped_string _path = get_string(path);

    load(_completable, _path);
}

JNIEXPORT void JNICALL
Java_com_github_kr328_clash_core_bridge_Bridge_nativeFetchAndValid(JNIEnv *env, jobject thiz,
                                                                    jobject callback,
                                                                    jstring path,
                                                                    jstring url, jboolean force) {
    TRACE_METHOD();

    jobject _completable = new_global(callback);
    scoped_string _path = get_string(path);
    scoped_string _url = get_string(url);

    fetchAndValid(_completable, _path, _url, force);
}

JNIEXPORT void JNICALL
Java_com_github_kr328_clash_core_bridge_Bridge_nativeSetAgeSecretKey(JNIEnv *env, jobject thiz,
                                                                      jstring key) {
    TRACE_METHOD();

    if (key == NULL) {
        setAgeSecretKey(NULL);
        return;
    }

    scoped_string _key = get_string(key);

    setAgeSecretKey(_key);
}

JNIEXPORT jstring JNICALL
Java_com_github_kr328_clash_core_bridge_Bridge_nativeGenX25519KeyPair(JNIEnv *env, jobject thiz) {
    TRACE_METHOD();

    scoped_string response = genX25519KeyPair();

    if (response == NULL)
        return NULL;

    return new_string(response);
}

JNIEXPORT jstring JNICALL
Java_com_github_kr328_clash_core_bridge_Bridge_nativeGenHybridKeyPair(JNIEnv *env, jobject thiz) {
    TRACE_METHOD();

    scoped_string response = genHybridKeyPair();

    if (response == NULL)
        return NULL;

    return new_string(response);
}

JNIEXPORT jboolean JNICALL
Java_com_github_kr328_clash_core_bridge_Bridge_nativeVeritySecretKeys(JNIEnv *env, jobject thiz,
                                                                      jstring secret_keys) {
    TRACE_METHOD();

    if (secret_keys == NULL)
        return 0;

    scoped_string _secret_keys = get_string(secret_keys);

    return (jboolean) veritySecretKeys(_secret_keys);
}

JNIEXPORT jstring JNICALL
Java_com_github_kr328_clash_core_bridge_Bridge_nativeToPublicKeys(JNIEnv *env, jobject thiz,
                                                                  jstring secret_keys) {
    TRACE_METHOD();

    if (secret_keys == NULL)
        return NULL;

    scoped_string _secret_keys = get_string(secret_keys);
    scoped_string response = toPublicKeys(_secret_keys);

    if (response == NULL)
        return NULL;

    return new_string(response);
}

JNIEXPORT jboolean JNICALL
Java_com_github_kr328_clash_core_bridge_Bridge_nativeVerityPublicKeys(JNIEnv *env, jobject thiz,
                                                                      jstring public_keys) {
    TRACE_METHOD();

    if (public_keys == NULL)
        return 0;

    scoped_string _public_keys = get_string(public_keys);

    return (jboolean) verityPublicKeys(_public_keys);
}

JNIEXPORT jstring JNICALL
Java_com_github_kr328_clash_core_bridge_Bridge_nativeReadOverride(JNIEnv *env, jobject thiz,
                                                                  jint slot) {
    TRACE_METHOD();

    scoped_string response = readOverride(slot);

    return new_string(response);
}

JNIEXPORT void JNICALL
Java_com_github_kr328_clash_core_bridge_Bridge_nativeWriteOverride(JNIEnv *env, jobject thiz,
                                                                   jint slot,
                                                                   jstring content) {
    TRACE_METHOD();

    scoped_string _content = get_string(content);

    writeOverride(slot, _content);
}

JNIEXPORT void JNICALL
Java_com_github_kr328_clash_core_bridge_Bridge_nativeClearOverride(JNIEnv *env, jobject thiz,
                                                                   jint slot) {
    TRACE_METHOD();

    clearOverride(slot);
}

JNIEXPORT jstring JNICALL
Java_com_github_kr328_clash_core_bridge_Bridge_nativeQueryConfiguration(JNIEnv *env, jobject thiz) {
    TRACE_METHOD();

    scoped_string response = queryConfiguration();

    return new_string(response);
}

JNIEXPORT jobject JNICALL
Java_com_github_kr328_clash_core_bridge_Bridge_nativeCallLocalApi(JNIEnv *env, jobject thiz,
                                                                  jstring method,
                                                                  jstring path,
                                                                  jbyteArray body,
                                                                  jint timeout_ms) {
    TRACE_METHOD();

    scoped_string _method = get_string(method);
    scoped_string _path = get_string(path);

    jbyte *body_ptr = NULL;
    jsize body_len = 0;
    if (body != NULL) {
        body_len = (*env)->GetArrayLength(env, body);
        if (body_len > 0) {
            body_ptr = (*env)->GetByteArrayElements(env, body, NULL);
        }
    }

    int status_code = 0;
    int resp_len = 0;
    char *err_msg = NULL;

    void *resp_data = callLocalApi(
            _method,
            _path,
            body_ptr,
            (int) body_len,
            (int) timeout_ms,
            &status_code,
            &resp_len,
            &err_msg
    );

    if (body_ptr != NULL) {
        (*env)->ReleaseByteArrayElements(env, body, body_ptr, JNI_ABORT);
    }

    if (err_msg != NULL) {
        free(resp_data);
        throw_clash_exception(env, err_msg);
        free(err_msg);
        return NULL;
    }

    if (resp_len < 0) {
        resp_len = 0;
    }

    jbyteArray resp_array = (*env)->NewByteArray(env, (jsize) resp_len);
    if (resp_array == NULL) {
        free(resp_data);
        return NULL;
    }

    if (resp_len > 0 && resp_data != NULL) {
        (*env)->SetByteArrayRegion(env, resp_array, 0, (jsize) resp_len, (const jbyte *) resp_data);
    }
    free(resp_data);

    return (*env)->NewObject(
            env,
            c_local_api_response,
            m_local_api_response_init,
            (jint) status_code,
            resp_array
    );
}

JNIEXPORT jlong JNICALL
Java_com_github_kr328_clash_core_bridge_Bridge_nativeSubscribeLocalApi(JNIEnv *env, jobject thiz,
                                                                       jstring method,
                                                                       jstring path,
                                                                       jbyteArray body,
                                                                       jobject callback) {
    TRACE_METHOD();

    scoped_string _method = get_string(method);
    scoped_string _path = get_string(path);

    jbyte *body_ptr = NULL;
    jsize body_len = 0;
    if (body != NULL) {
        body_len = (*env)->GetArrayLength(env, body);
        if (body_len > 0) {
            body_ptr = (*env)->GetByteArrayElements(env, body, NULL);
        }
    }

    jobject _callback = new_global(callback);
    char *err_msg = NULL;

    int64_t id = subscribeLocalApi(
            _method,
            _path,
            body_ptr,
            (int) body_len,
            _callback,
            &err_msg
    );

    if (body_ptr != NULL) {
        (*env)->ReleaseByteArrayElements(env, body, body_ptr, JNI_ABORT);
    }

    if (id <= 0 || err_msg != NULL) {
        del_global(_callback);
        throw_clash_exception(env, err_msg != NULL ? err_msg : "subscribe local API failed");
        free(err_msg);
        return 0;
    }

    return (jlong) id;
}

JNIEXPORT void JNICALL
Java_com_github_kr328_clash_core_bridge_Bridge_nativeUnsubscribeLocalApi(JNIEnv *env, jobject thiz,
                                                                         jlong id) {
    TRACE_METHOD();

    unsubscribeLocalApi((int64_t) id);
}

static void call_tun_interface_mark_socket_impl(void *tun_interface, int fd) {
    TRACE_METHOD();

    ATTACH_JNI();

    (*env)->CallVoidMethod(env, (jobject) tun_interface,
                           (jmethodID) m_tun_interface_mark_socket,
                           (jint) fd);
}

static int call_tun_interface_query_socket_uid_impl(void *tun_interface, int protocol,
                                                    const char *source, const char *target) {
    TRACE_METHOD();

    ATTACH_JNI();

    return (*env)->CallIntMethod(env, (jobject) tun_interface,
                                 (jmethodID) m_tun_interface_query_socket_uid,
                                 (jint) protocol,
                                 (jstring) new_string(source),
                                 (jstring) new_string(target));
}

static void call_completable_complete_impl(void *completable, const char *exception) {
    TRACE_METHOD();

    ATTACH_JNI();

    if (exception == NULL) {
        (*env)->CallBooleanMethod(env,
                                  (jobject) completable,
                                  (jmethodID) m_completable_complete,
                                  (jobject) o_unit);
    } else {
        jthrowable _exception = (jthrowable)
                (*env)->NewObject(env,
                                  (jclass) c_clash_exception,
                                  (jmethodID) m_clash_exception,
                                  (jstring) new_string(exception)
                );

        (*env)->CallBooleanMethod(env,
                                  (jobject) completable,
                                  (jmethodID) m_completable_complete_exceptionally,
                                  (jobject) _exception);
    }
}

static void call_fetch_callback_report_impl(void *fetch_callback, const char *status_json) {
    TRACE_METHOD();

    ATTACH_JNI();

    jstring _status_json = new_string(status_json);

    (*env)->CallVoidMethod(env,
                           (jobject) fetch_callback,
                           (jmethodID) m_fetch_callback_report,
                           (jstring) _status_json);
}

static void call_fetch_callback_complete_impl(void *fetch_callback, const char *error) {
    TRACE_METHOD();

    ATTACH_JNI();

    jstring _error = NULL;

    if (error != NULL)
        _error = new_string(error);

    (*env)->CallVoidMethod(env,
                           (jobject) fetch_callback,
                           (jmethodID) m_fetch_callback_complete,
                           (jstring) _error);
}

static int call_local_api_event_impl(void *callback, int status, const void *payload, int payload_len) {
    TRACE_METHOD();

    ATTACH_JNI();

    if ((*env)->PushLocalFrame(env, 16) < 0) {
        jni_catch_exception(env);
        return 0;
    }

    if (payload_len < 0) {
        payload_len = 0;
    }

    jbyteArray array = (*env)->NewByteArray(env, (jsize) payload_len);
    if (array == NULL) {
        jni_catch_exception(env);
        (*env)->PopLocalFrame(env, NULL);
        return 0;
    }

    if (payload_len > 0 && payload != NULL) {
        (*env)->SetByteArrayRegion(env, array, 0, (jsize) payload_len, (const jbyte *) payload);
    }

    jboolean keep_going = (*env)->CallBooleanMethod(
            env,
            (jobject) callback,
            m_local_api_callback_on_event,
            (jint) status,
            array
    );

    int has_exception = jni_catch_exception(env);
    (*env)->PopLocalFrame(env, NULL);

    if (has_exception) {
        return 0;
    }

    return keep_going ? 1 : 0;
}

static void call_local_api_closed_impl(void *callback) {
    TRACE_METHOD();

    ATTACH_JNI();

    if ((*env)->PushLocalFrame(env, 8) < 0) {
        jni_catch_exception(env);
        return;
    }

    (*env)->CallVoidMethod(
            env,
            (jobject) callback,
            m_local_api_callback_on_closed
    );

    jni_catch_exception(env);
    (*env)->PopLocalFrame(env, NULL);
}

static int open_content_impl(const char *url, char *error, int error_length) {
    TRACE_METHOD();

    ATTACH_JNI();

    int fd = (*env)->CallStaticIntMethod(env, c_content, m_open, new_string(url));

    if ((*env)->ExceptionCheck(env)) {
        jthrowable exception = (*env)->ExceptionOccurred(env);

        (*env)->ExceptionClear(env);

        jstring message = (jstring) (*env)->CallObjectMethod(
                env,
                (jthrowable) exception,
                (jmethodID) m_get_message
        );

        if (message == NULL) {
            strncpy(error, "unknown", error_length - 1);
        } else {
            scoped_string _message = get_string(message);

            strncpy(error, _message, error_length - 1);
        }

        return -1;
    }

    return fd;
}

static void release_jni_object_impl(void *obj) {
    TRACE_METHOD();

    ATTACH_JNI();

    del_global((jobject) obj);
}

JNIEXPORT jint JNICALL
JNI_OnLoad(JavaVM *vm, void *reserved) {
    TRACE_METHOD();

    JNIEnv *env = NULL;

    if ((*vm)->GetEnv(vm, (void **) &env, JNI_VERSION_1_6) != JNI_OK)
        return JNI_ERR;

    initialize_jni(vm, env);

    jclass c_tun_interface = find_class("com/github/kr328/clash/core/bridge/TunInterface");
    jclass c_completable = find_class("kotlinx/coroutines/CompletableDeferred");
    jclass c_fetch_callback = find_class("com/github/kr328/clash/core/bridge/FetchCallback");
    jclass _c_local_api_response = find_class("com/github/kr328/clash/core/bridge/LocalApiResponse");
    jclass c_local_api_callback = find_class("com/github/kr328/clash/core/bridge/LocalApiCallback");
    jclass _c_clash_exception = find_class("com/github/kr328/clash/core/bridge/ClashException");
    jclass _c_content = find_class("com/github/kr328/clash/core/bridge/Content");
    jclass c_throwable = find_class("java/lang/Throwable");
    jclass c_unit = find_class("kotlin/Unit");

    m_tun_interface_mark_socket = find_method(c_tun_interface, "markSocket",
                                              "(I)V");
    m_tun_interface_query_socket_uid = find_method(c_tun_interface, "querySocketUid",
                                                   "(ILjava/lang/String;Ljava/lang/String;)I");
    m_completable_complete = find_method(c_completable, "complete",
                                         "(Ljava/lang/Object;)Z");
    m_fetch_callback_report = find_method(c_fetch_callback, "report",
                                          "(Ljava/lang/String;)V");
    m_fetch_callback_complete = find_method(c_fetch_callback, "complete",
                                            "(Ljava/lang/String;)V");
    m_completable_complete_exceptionally = find_method(c_completable, "completeExceptionally",
                                                       "(Ljava/lang/Throwable;)Z");
    m_local_api_response_init = find_method(_c_local_api_response, "<init>",
                                            "(I[B)V");
    m_local_api_callback_on_event = find_method(c_local_api_callback, "onEvent",
                                                "(I[B)Z");
    m_local_api_callback_on_closed = find_method(c_local_api_callback, "onClosed",
                                                 "()V");
    m_clash_exception = find_method(_c_clash_exception, "<init>",
                                    "(Ljava/lang/String;)V");
    m_get_message = find_method(c_throwable, "getMessage",
                                "()Ljava/lang/String;");
    m_open = (*env)->GetStaticMethodID(env, _c_content, "open",
                                       "(Ljava/lang/String;)I");

    o_unit = (*env)->GetStaticObjectField(env, c_unit,
                                          (*env)->GetStaticFieldID(env, c_unit, "INSTANCE",
                                                                   "Lkotlin/Unit;"));

    c_clash_exception = (jclass) new_global(_c_clash_exception);
    c_local_api_response = (jclass) new_global(_c_local_api_response);
    c_content = (jclass) new_global(_c_content);
    o_unit = new_global(o_unit);

    mark_socket_func = &call_tun_interface_mark_socket_impl;
    query_socket_uid_func = &call_tun_interface_query_socket_uid_impl;
    complete_func = &call_completable_complete_impl;
    fetch_report_func = &call_fetch_callback_report_impl;
    fetch_complete_func = &call_fetch_callback_complete_impl;
    local_api_event_func = &call_local_api_event_impl;
    local_api_closed_func = &call_local_api_closed_impl;
    open_content_func = &open_content_impl;
    release_object_func = &release_jni_object_impl;

    return JNI_VERSION_1_6;
}
