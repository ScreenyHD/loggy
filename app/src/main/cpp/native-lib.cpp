#include <jni.h>
#include <string>
#include <queue>
#include <mutex>
#include <condition_variable>
#include <thread>
#include <android/log.h>
#include <vector>

#define LOG_TAG "LoggyNative"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, LOG_TAG, __VA_ARGS__)
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, __VA_ARGS__)

struct EncodedPacket {
    std::vector<uint8_t> data;
    int64_t pts;
    bool isKeyFrame;
};

class MuxerQueue {
private:
    std::queue<EncodedPacket> queue;
    std::mutex mutex;
    std::condition_variable cv;
    bool isRunning = false;
    std::thread workerThread;

    void processQueue() {
        while (isRunning) {
            std::unique_lock<std::mutex> lock(mutex);
            cv.wait(lock, [this] { return !queue.empty() || !isRunning; });

            while (!queue.empty()) {
                EncodedPacket packet = std::move(queue.front());
                queue.pop();
                lock.unlock();

                // TODO: Write packet to actual MediaMuxer via NDK AMediaMuxer
                // For now, we simulate the writing process.
                
                lock.lock();
            }
        }
    }

public:
    void start() {
        if (!isRunning) {
            isRunning = true;
            workerThread = std::thread(&MuxerQueue::processQueue, this);
            LOGI("Muxer queue started.");
        }
    }

    void stop() {
        if (isRunning) {
            isRunning = false;
            cv.notify_one();
            if (workerThread.joinable()) {
                workerThread.join();
            }
            LOGI("Muxer queue stopped.");
        }
    }

    void enqueue(const uint8_t* data, size_t size, int64_t pts, bool isKeyFrame) {
        std::lock_guard<std::mutex> lock(mutex);
        queue.push({std::vector<uint8_t>(data, data + size), pts, isKeyFrame});
        cv.notify_one();
    }
};

MuxerQueue globalQueue;

extern "C" JNIEXPORT void JNICALL
Java_com_example_loggy_pipeline_NativeMuxer_startMuxer(JNIEnv* env, jobject /* this */) {
    globalQueue.start();
}

extern "C" JNIEXPORT void JNICALL
Java_com_example_loggy_pipeline_NativeMuxer_stopMuxer(JNIEnv* env, jobject /* this */) {
    globalQueue.stop();
}

extern "C" JNIEXPORT void JNICALL
Java_com_example_loggy_pipeline_NativeMuxer_enqueuePacket(
        JNIEnv* env,
        jobject /* this */,
        jbyteArray data,
        jlong pts,
        jboolean isKeyFrame) {
    
    jsize len = env->GetArrayLength(data);
    jbyte* buffer = env->GetByteArrayElements(data, nullptr);
    
    globalQueue.enqueue(reinterpret_cast<uint8_t*>(buffer), len, pts, isKeyFrame);
    
    env->ReleaseByteArrayElements(data, buffer, JNI_ABORT);
}
