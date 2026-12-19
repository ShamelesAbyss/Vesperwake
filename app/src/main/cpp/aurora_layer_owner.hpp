// SPDX-License-Identifier: Apache-2.0
#pragma once
#include "aurora.hpp"
#include <memory>
#include <utility>
#include <vector>

namespace eidolith::aurora {
// stage, current and publish belong to one owner thread.
// Readers can retain the returned immutable snapshot after a safe handoff.
class LayerOwner {
public:
    struct Source {
        int left, top, w, h;
        bool detail;
        std::uint64_t epoch;
        std::vector<uint> cells;
    };
    struct Layer { Source source; std::vector<uint> pixels; };
    using Published = std::shared_ptr<const Layer>;
private:
    struct Identity {};
    std::shared_ptr<const Identity> identity_ = std::make_shared<const Identity>();
    Published current_;
    static PreparedSource view(const Source& s) noexcept {
        return {s.left,s.top,s.w,s.h,s.cells.data(),s.cells.size(),s.detail,s.epoch};
    }
public:
    class Ticket {
        friend class LayerOwner;
        std::shared_ptr<const Identity> owner_;
        Published base_, candidate_;
        std::size_t written_ = 0;
    public:
        std::size_t written() const noexcept { return written_; }
    };
    LayerOwner() = default;
    LayerOwner(const LayerOwner&) = delete;
    LayerOwner& operator=(const LayerOwner&) = delete;
    Published current() const noexcept { return current_; }

    Ticket stage(const Source& requested) const {
        if (requested.w<3 || requested.w>96 || requested.h<3 || requested.h>96 ||
            requested.cells.size()!=std::size_t(requested.w)*std::size_t(requested.h))
            return {};
        auto next = std::make_shared<Layer>();
        next->source = requested;
        const auto n = view(next->source);
        const auto base = current_;
        const auto p = base ? view(base->source) : PreparedSource{};
        const bool compatible = base && p.left==n.left && p.top==n.top && p.w==n.w &&
            p.h==n.h && p.detail==n.detail && p.epoch==n.epoch;
        const auto size = std::size_t(n.w-2)*std::size_t(n.h-2)*576;
        if (compatible) next->pixels = base->pixels;
        else next->pixels.resize(size);
        std::size_t count=0;
        if (!refresh(n,compatible ? &p : nullptr,next->pixels.data(),size,count))
            return {};
        Ticket out;
        out.owner_=identity_; out.base_=base; out.candidate_=std::move(next);
        out.written_=count;
        return out;
    }
    bool publish(const Ticket& ticket) noexcept {
        if (ticket.owner_!=identity_ || !ticket.candidate_ || current_!=ticket.base_)
            return false;
        current_=ticket.candidate_;
        return true;
    }
};
}
