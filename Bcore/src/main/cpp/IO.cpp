#include "IO.h"
#include "Log.h"
#include "Utils/NativePathRouter.h"
#include <algorithm>
#include <atomic>
#include <cstring>
#include <memory>
#include <mutex>
#include <vector>

namespace {

struct RuleSnapshot {
    std::vector<NativePathRouter::RouteRule> rules;
    bool hasSharedAssets = false;
};

std::mutex gWriteMutex;
std::atomic<const RuleSnapshot *> gSnapshot{nullptr};
// Retired snapshots stay alive for process lifetime so lock-free readers inside
// libc syscall hooks never observe freed memory without taking any lock.
std::vector<std::unique_ptr<RuleSnapshot>> gRetiredSnapshots;

bool isSharedAssetRelocatePath(const char *relocatePath) noexcept {
    return relocatePath != nullptr &&
           std::strstr(relocatePath, "/storage/emulated/shared/Android/") != nullptr;
}

} // namespace

bool IO::hasSharedAssetRules() noexcept {
    const RuleSnapshot *snap = gSnapshot.load(std::memory_order_acquire);
    return snap != nullptr && snap->hasSharedAssets;
}

const char *IO::redirectSharedAssetPath(const char *path,
                                        char *outBuf,
                                        size_t outSize) noexcept {
    const RuleSnapshot *snap = gSnapshot.load(std::memory_order_acquire);
    if (!snap || !snap->hasSharedAssets) {
        return path;
    }
    return NativePathRouter::rewriteSharedAssetPath(snap->rules, path, outBuf, outSize);
}

jstring IO::redirectPath(JNIEnv *env, jstring path) {
    return BoxCore::redirectPathString(env, path);
}

jobject IO::redirectPath(JNIEnv *env, jobject path) {
    return BoxCore::redirectPathFile(env, path);
}

void IO::addRule(const char *targetPath, const char *relocatePath) {
    if (!targetPath || !relocatePath || targetPath[0] == '\0' || relocatePath[0] == '\0') {
        return;
    }

    std::lock_guard<std::mutex> lock(gWriteMutex);
    auto next = std::make_unique<RuleSnapshot>();
    if (const RuleSnapshot *current = gSnapshot.load(std::memory_order_relaxed)) {
        next->rules = current->rules;
        next->hasSharedAssets = current->hasSharedAssets;
    }

    NativePathRouter::RouteRule rule;
    rule.targetPrefix = targetPath;
    rule.relocatePrefix = relocatePath;
    rule.sharedAsset = isSharedAssetRelocatePath(relocatePath);
    if (rule.sharedAsset) {
        next->hasSharedAssets = true;
    }

    auto insertPos = std::find_if(
            next->rules.begin(),
            next->rules.end(),
            [&](const NativePathRouter::RouteRule &existing) {
                return existing.targetPrefix.size() < rule.targetPrefix.size();
            });
    next->rules.insert(insertPos, std::move(rule));

    const RuleSnapshot *published = next.get();
    gRetiredSnapshots.push_back(std::move(next));
    gSnapshot.store(published, std::memory_order_release);
}

void IO::init(JNIEnv *env) {
    (void) env;
}
