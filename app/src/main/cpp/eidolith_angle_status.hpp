// SPDX-License-Identifier: Apache-2.0
#pragma once

namespace eidolith::angle {
enum class Status : int {
    Opened=0, Queued=1,
    InvalidRequest=-1, Blocked=-2, Quarantined=-3,
    Display=-10, Config=-11, NativeWindow=-12, Geometry=-13,
    EglApi=-14, EglContext=-15, EglSurface=-16, EglCurrent=-17,
    ExtentQuery=-18, ExtentMismatch=-19, Driver=-20, Es3=-21,
    Shader=-22, Atlas=-23, StaleTicket=-24, Packet=-25,
    PreDrawError=-26, Draw=-27, Swap=-28, PolicyBridge=-29, Memory=-30,
    Companion=-31, Readback=-32, AtlasFormat=-33,
};
constexpr int code(Status s) noexcept { return static_cast<int>(s); }
}
