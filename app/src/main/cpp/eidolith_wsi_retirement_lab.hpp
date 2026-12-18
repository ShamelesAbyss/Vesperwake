// SPDX-License-Identifier: Apache-2.0
#pragma once

// Included only in the opt-in translation unit after its existing WSI helpers.
namespace {
namespace retirement=eidolith::experimental::wsi;
std::atomic<bool> fencedOwnerClaimed{false};  // One fenced generation, including quarantine.

class FencedOneShotOwner final {
public:
    // Both JNI entry points and thread-local destruction run on the same fixture
    // worker. No other thread may inspect native handles or advance the proof.
    ~FencedOneShotOwner() { abandon(); }

    const char* begin(JNIEnv* env,jobject surface) {
        if(!surface || preview_) return "Unavailable: missing, or already owned, fenced surface";
        bool free=false;
        if(!fencedOwnerClaimed.compare_exchange_strong(free,true,std::memory_order_acq_rel))
            return "Unavailable: fenced WSI generation occupied or quarantined";
        claim_=true;
        try {
            preview_=std::make_unique<Preview>();
            auto& p=*preview_;
            p.explicitlyFenced=true;
            p.window=ANativeWindow_fromSurface(env,surface);
            if(env->ExceptionCheck()) { abandon(); return nullptr; }
            if(!p.window) { abandon(); return "Unavailable: unowned fenced native window"; }
            if(const auto failure=initialize(p,nullptr)) { abandon(); return failure; }
            const auto outcome=submitFrame(p,nullptr);
            if(!p.presentationAccounted || p.acquirePending || p.imageOwed || !p.submitted) {
                abandon();
                return outcome;
            }

            // Exactly one submission and fence pair. Close seals it forever,
            // and this owner has no further draw entry for that generation.
            retirement::RetirementProof<1>::Inputs input;
            input.new_submissions_blocked=true;
            input.surface_generation_sealed=true;
            input.no_acquired_image_unaccounted_for=true;
            input.last_render=p.rendered;
            input.render_submitted=true;
            input.any_present_attempted=true;
            input.explicit_present_fences_enabled=true;
            input.every_present_accounted_for=true;
            input.presents[0]=p.presentDone;
            input.pending_presents=1;
            proof_.emplace(p.device,vkGetFenceStatus,input);
            return std::strcmp(outcome,"Vulkan present queued")==0 ?
                "WSI fenced frame queued; retirement pending" : "Unavailable: unstable fenced surface";
        } catch(...) {
            abandon();
            throw;
        }
    }

    const char* pollClose() {
        if(!preview_ || !proof_) return "Unavailable: no fenced WSI generation on this worker";
        switch(proof_->step()) {
            case retirement::Retirement::waiting: return "WSI fenced retirement pending";
            case retirement::Retirement::retireable:
                preview_->retirementProven=true;
                abandon();
                return "WSI fenced retirement proved";
            case retirement::Retirement::quarantine:
                abandon();
                return "Unavailable: fenced WSI generation quarantined";
        }
        return "Unavailable: fenced WSI retirement state";
    }

private:
    void abandon() {
        if(!claim_) return;
        const bool invalid=preview_ && !preview_->retirementProven && (preview_->acquirePending ||
            preview_->imageOwed || preview_->submitted || preview_->presentArmed);
        proof_.reset();
        if(invalid) {
            // Intentionally retain the device/window/one swapchain for process
            // lifetime. Never invoke Vulkan destruction on uncertain ownership.
            (void)preview_.release();
        } else {
            preview_.reset();
            fencedOwnerClaimed.store(false,std::memory_order_release);
        }
        claim_=false;
    }

    bool claim_{};
    std::unique_ptr<Preview> preview_;
    std::optional<retirement::RetirementProof<1>> proof_;
};
thread_local FencedOneShotOwner fencedOneShotOwner;
}

extern "C" JNIEXPORT jstring JNICALL
Java_com_shamelessabyss_vesperwake_eidolith_EidolithStrataPresentFenceLab_nativeBegin(JNIEnv* env,jclass,jobject surface) {
    if(strataSession) return env->NewStringUTF("Unavailable: legacy WSI session on fenced worker");
    try {
        const auto result=fencedOneShotOwner.begin(env,surface);
        return result ? env->NewStringUTF(result) : nullptr;
    } catch(const std::exception& failure) { return sessionError(env,failure); }
    catch(...) { return env->NewStringUTF("Unavailable: unexpected fenced WSI initialization"); }
}

extern "C" JNIEXPORT jstring JNICALL
Java_com_shamelessabyss_vesperwake_eidolith_EidolithStrataPresentFenceLab_nativePollClose(JNIEnv* env,jclass) {
    return env->NewStringUTF(fencedOneShotOwner.pollClose());
}
