// SPDX-License-Identifier: Apache-2.0
#pragma once
#include "aurora_pixels.h"
#include <cstddef>
namespace eidolith::aurora {
// The owner retains the snapshot that produced the unpublished destination.
// Never patch a live consumer or a different art revision.
struct PreparedSource {
    int left, top, w, h;
    const uint* cells;
    std::size_t count;
    bool detail;
    std::uint64_t epoch;
};

// Resolved tile ID in bits 0..7, signed depth in 8..15, steppe in bit 16.
// One-cell halo. Non-overlapping caller-owned buffers, no retained pointers.
inline bool refresh(const PreparedSource& next, const PreparedSource* previous,
                    uint* dst,std::size_t pixels,std::size_t& written) noexcept {
    const auto& [left,top,w,h,cells,count,detail,epoch]=next;
    if(!dst || !cells || w<3 || h<3 || w>96 || h>96 || left< -1000096 || left>1000096 ||
       top< -1000096 || top>1000096 || count!=std::size_t(w*h) ||
       pixels!=std::size_t((w-2)*(h-2)*576)) return false;
    for(std::size_t i=0;i<count;++i)
        if((cells[i]&255u)>5u || cells[i]>0x1ffffu) return false;
    const uint* old=previous && previous->w==w && previous->h==h &&
        previous->left==left && previous->top==top && previous->detail==detail &&
        previous->epoch==epoch && previous->count==count && previous->cells!=cells
        ? previous->cells : nullptr;
    written=0;
    for(int row=1;row<h-1;++row) for(int col=1;col<w-1;++col) {
        const int i=row*w+col;
        // pixel() reads its own descriptor and just the vertical support IDs.
        // Include the outer halo so an adjacent chunk can lose its last root.
        if(old && old[i]==cells[i] && ((old[i-w]^cells[i-w])&255u)==0 &&
           ((old[i+w]^cells[i+w])&255u)==0) continue;
        ++written;
        for(int v=0;v<24;++v) for(int u=0;u<24;++u)
            dst[((row-1)*24+v)*(w-2)*24+(col-1)*24+u]=
                pixel(left+col,top+row,u,v,cells[i],cells[i-w],cells[i+w],int(detail));
    }
    return true;
}

inline bool prepare(int left,int top,int w,int h,const uint* cells,std::size_t count,
                    uint* dst,std::size_t pixels,bool detail) noexcept {
    std::size_t written=0;
    return refresh({left,top,w,h,cells,count,detail,0},nullptr,dst,pixels,written);
}
}
