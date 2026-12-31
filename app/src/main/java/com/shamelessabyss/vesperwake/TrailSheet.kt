// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import com.shamelessabyss.vesperwake.core.PrismaAtlas

/** Baked joints. The field greaves and the coat share the knees,
 * even when a boot folds a full shank length behind the thigh. */
internal class ArcCut(
    val rearX:Int,val rearY:Int,val leadX:Int,val leadY:Int,
    val handX:Int,val handY:Int,val elbowY:Int,val scarfY:Int,
    val elbowX:Int=21,
    // Center of the second glove on a two-handed haft, in sheet texels.
    val backX:Int=0,val backY:Int=0
)

/** Attachment points on a right-facing 32 × 48 Hero. Offsets are from the
 * standing head and chest. Boot centers use sheet pixels, before facing. */
internal enum class TrailPose(
    val slot:Int,val headX:Int,val headY:Int,val chest:Int,
    val heel:Int,val toe:Int,val heelY:Int,val toeY:Int,val lampX:Int,val lampY:Int,
    val arc:ArcCut?=null
) {
    NORMAL(-1, 0,0,0, 11,21,44,44,3,29),
    KNEEL(0, 3,10,8, 8,24,44,44,2,34),
    PROWL(1, 3,11,9, 11,22,43,44,3,35),
    PLANT(2, 4,10,8, 7,25,44,43,1,33),
    HANG(3, -2,1,0, 8,23,44,40,2,28),
    REACH(4, -3,0,-1, 9,23,44,38,1,27),
    HAUL(5, -2,2,1, 6,24,42,39,3,26),
    COIL(6, 1,4,4, 10,23,44,44,2,30),
    DRIVE(7, 4,10,7, 4,21,39,44,0,24),
    SKID(8, -1,4,4, 10,25,44,44,2,33),
    DEFLECT(9, 2,3,3, 8,22,44,44,1,28),
    BRACE(10, -2,2,2, 8,22,44,44,3,30),
    LUNGE(11, 4,2,2, 6,25,44,44,1,26),

    // One heartbeat. The lamp follows the shoulder with a slight delay.
    REST(12, 0,0,0, 11,21,44,44,3,29),
    RIBS(13, 0,0,-1, 11,21,44,44,3,29),
    INHALE(14, 0,-1,-1, 11,21,44,44,4,28),
    RELEASE(15, 0,-1,0, 11,21,44,44,4,29),
    LISTEN(16, 1,-1,0, 11,21,44,44,2,29),
    GLANCE(17, 2,0,0, 11,21,44,44,2,30),

    // In each half cycle the supporting boot travels about 21 pixels
    // backwards. The other knee leads its toe through the swing.
    STEP_0(18, 1,0,0, 5,25,44,44,1,29),
    STEP_1(19, 1,1,1, 6,22,42,44,1,30),
    STEP_2(20, 1,1,1, 9,18,40,44,2,30),
    STEP_3(21, 0,0,0, 13,15,39,44,3,29),
    STEP_4(22, 0,-1,-1, 18,11,40,44,4,28),
    STEP_5(23, 1,-1,-1, 23,8,42,44,5,28),
    STEP_6(24, 1,0,0, 25,5,44,44,6,29),
    STEP_7(25, 1,1,1, 22,6,44,42,6,30),
    STEP_8(26, 1,1,1, 18,9,44,40,5,30),
    STEP_9(27, 0,0,0, 15,13,44,39,4,29),
    STEP_10(28, 0,-1,-1, 11,18,44,40,3,28),
    STEP_11(29, 1,-1,-1, 8,23,44,42,2,28),

    RUN_0(30, 3,1,1, 4,25,41,44,0,27),
    RUN_1(31, 3,2,2, 4,22,38,44,0,25),
    RUN_2(32, 3,2,2, 7,18,36,44,1,25),
    RUN_3(33, 2,1,1, 12,15,36,44,3,26),
    RUN_4(34, 2,0,0, 19,11,37,44,5,29),
    RUN_5(35, 2,-1,-1, 24,8,40,42,6,27),
    RUN_6(36, 3,1,1, 25,4,44,41,7,26),
    RUN_7(37, 3,2,2, 22,4,44,38,7,28),
    RUN_8(38, 3,2,2, 18,7,44,36,6,30),
    RUN_9(39, 2,1,1, 15,12,44,36,4,30),
    RUN_10(40, 2,0,0, 11,19,44,37,2,29),
    RUN_11(41, 2,-1,-1, 8,24,42,40,1,27),

    SAIL_0(42, 0,-1,-1, 8,21,40,43,1,25),
    SAIL_1(43, 1,-1,-1, 7,20,39,42,1,24),
    SAIL_2(44, 1,0,0, 6,19,38,42,0,25),
    SAIL_3(45, 0,0,0, 7,20,39,43,0,26),
    STOOP(46, 3,3,2, 5,22,38,41,0,22),
    PLUNGE(47, 4,4,3, 6,24,36,40,0,21),

    // Spear counter. The tip has already struck on the authoritative
    // tick. Bring the weapon back over the lead boot, then settle.
    SET_POINT(48, -2,2,2, 8,22,44,44,4,28),
    POISE(49, -1,1,1, 8,22,44,44,4,27),
    FLECHE(50, 5,6,5, 4,25,41,44,0,24),
    EXTEND(51, 4,5,4, 5,25,42,44,0,25),
    DRAW_BACK(52, 2,3,3, 6,24,43,44,1,27),
    GATHER(53, 0,2,2, 8,23,44,44,2,29),

    // A driven swing and two short palms for setting blocks. The heel
    // lifts under load. The leading sole remains on the original row.
    LIFT_TOOL(54,-1,0,0, 8,22,44,44,3,28),
    HIGH_TOOL(55,-3,-1,-1, 7,22,44,44,4,27),
    CAST_TOOL(56,0,1,1, 6,23,43,44,2,27),
    BITE_TOOL(57,4,5,5, 5,24,41,44,0,25),
    LOW_TOOL(58,5,7,6, 6,24,42,44,1,27),
    TUCK_TOOL(59,2,3,3, 7,23,43,44,2,28),
    CUP(60,1,3,3, 9,22,44,44,3,30),
    SET_LOW(61,4,6,6, 7,24,43,44,1,29),
    RELEASE_LOW(62,3,4,4, 8,23,44,44,2,30),
    REACH_UP(63,-1,1,1, 9,23,44,44,2,29),
    SET_HIGH(64,0,-1,-1, 8,24,42,44,1,26),
    RELEASE_HIGH(65,1,0,0, 8,23,43,44,2,28),

    // The release precedes the first painted frame. The rear elbow
    // clears the string, then the lead heel takes the return.
    LOOSE_HIGH_0(66, -1,-1,0, 6,24,44,44,2,27),
    LOOSE_HIGH_1(67, -3,-2,-1, 6,24,44,44,2,26),
    LOOSE_HIGH_2(68, -4,-1,0, 6,24,44,44,1,26),
    LOOSE_HIGH_3(69, -3,0,1, 7,24,44,44,1,27),
    LOOSE_HIGH_4(70, -2,1,2, 8,24,43,44,2,28),
    LOOSE_HIGH_5(71, -1,0,1, 9,23,44,44,3,28),
    LOOSE_LEVEL_0(72, 0,0,0, 6,24,44,44,2,27),
    LOOSE_LEVEL_1(73, -2,-1,-1, 6,24,44,44,2,26),
    LOOSE_LEVEL_2(74, -3,0,0, 6,24,44,44,1,26),
    LOOSE_LEVEL_3(75, -2,1,1, 7,24,44,44,1,27),
    LOOSE_LEVEL_4(76, -1,2,2, 8,24,43,44,2,28),
    LOOSE_LEVEL_5(77, 0,1,1, 9,23,44,44,3,28),
    LOOSE_LOW_0(78, 1,1,0, 6,24,44,44,2,27),
    LOOSE_LOW_1(79, -1,0,-1, 6,24,44,44,2,26),
    LOOSE_LOW_2(80, -2,1,0, 6,24,44,44,1,26),
    LOOSE_LOW_3(81, -1,2,1, 7,24,44,44,1,27),
    LOOSE_LOW_4(82, 0,3,2, 8,24,43,44,2,28),
    LOOSE_LOW_5(83, 1,2,1, 9,23,44,44,3,28),

    // The last pushing foot peels away, the lead thigh comes up, then the
    // hem and lamp float past the shoulders on the way back down. No change
    // to the world anchor. Contact, compression and recovery share row 45.
    AIR_LAUNCH(84, 3,0,0, 7,18,43,40, 2,31, ArcCut(11,36,24,33, -1,0,24,26)),
    AIR_RISE(85, 2,-2,-1, 6,19,41,36, 1,30, ArcCut(12,34,26,29, -2,-1,21,25)),
    AIR_TUCK(86, 1,-2,-1, 6,18,38,34, 0,28, ArcCut(13,33,26,28, -3,-2,19,23)),
    AIR_APEX(87, 0,-1,0, 7,19,36,35, 0,25, ArcCut(15,32,26,29, -2,-2,21,20)),
    AIR_TIP(88, 1,1,1, 6,21,36,38, 0,22, ArcCut(14,33,26,31, 0,0,24,16)),
    AIR_FALL(89, 2,2,1, 6,23,38,41, 0,19, ArcCut(13,34,25,34, 0,1,26,12)),
    AIR_REACH(90, 1,2,1, 8,25,41,43, 0,18, ArcCut(12,35,23,35, -1,1,26,10)),
    LAND_TOUCH(91, 1,2,2, 8,25,42,44, 0,21, ArcCut(12,36,22,36, -1,1,27,12)),
    LAND_SINK(92, 4,5,6, 7,24,44,44, 1,30, ArcCut(12,40,26,38, 0,3,32,17)),
    LAND_RISE(93, 2,3,3, 9,23,44,44, 3,32, ArcCut(13,37,24,36, -1,1,28,24)),

    // Set the forward foot and lower the hips. Impact drives the rim
    // into the tucked elbow before the planted leg throws it back up.
    GUARD_RAISE(94, 0,1,1, 10,23,44,42, 3,30, ArcCut(13,36,24,34, -3,0,28,26,18)),
    GUARD_PLANT(95, 1,3,3, 7,25,43,44, 1,32, ArcCut(12,38,26,37, -1,-1,28,23,19)),
    GUARD_BRACE(96, 2,4,4, 5,25,44,44, 0,30, ArcCut(10,39,26,38, 0,-1,28,21,20)),
    PARRY_CONTACT(97, -3,3,5, 5,25,44,43, 0,24, ArcCut(9,40,23,36, -4,0,30,14,16)),
    PARRY_SWEEP(98, -1,-2,-1, 6,25,42,44, 1,29, ArcCut(13,36,26,35, 0,-2,20,17,22)),
    PARRY_RECOVER(99, 1,1,2, 8,24,44,44, 2,32, ArcCut(12,37,25,36, -1,-1,26,25,21)),

    // The head snaps away first. The lamp swings past on its own arc
    // as the heel catches, the chest folds, and the gait opens again.
    HURT_FLINCH(100, -4,-2,-1, 9,22,44,42, 5,29, ArcCut(12,35,20,33, -2,-2,24,24,20)),
    HURT_STAGGER(101, -6,0,1, 5,20,44,37, 3,32, ArcCut(10,36,23,31, -5,-1,26,21,16)),
    HURT_CATCH(102, -2,4,5, 5,22,44,40, 0,27, ArcCut(10,40,25,34, -4,0,30,13,17)),
    HURT_RECOIL(103, 4,7,7, 6,24,44,44, 0,22, ArcCut(13,41,26,39, 0,0,32,16,21)),
    HURT_REGAIN(104, 2,3,4, 8,24,43,44, 1,28, ArcCut(13,39,26,38, -1,0,30,20,20)),
    HURT_SETTLE(105, 0,1,1, 10,22,44,44, 3,31, ArcCut(13,37,23,36, 0,0,26,25,22)),

    // Lift from the knees. The leading boot catches the downstroke,
    // the rear heel lifts, and the weight settles on both feet.
    MAUL_LOAD(106, -1,4,5, 8,22,44,44, 4,34, ArcCut(12,39,24,37, -5,3,30,26,19, 18,32)),
    MAUL_LIFT(107, -4,0,1, 7,23,44,41, 3,31, ArcCut(11,36,24,34, -3,-7,23,24,22, 23,23)),
    MAUL_DRIVE(108, -1,1,2, 7,25,42,44, 1,30, ArcCut(13,37,26,35, 0,-3,24,20,23, 22,25)),
    MAUL_STRIKE(109, 4,6,6, 4,25,41,44, 1,29, ArcCut(13,38,26,38, 0,4,31,16,23, 21,27)),
    MAUL_DRAG(110, 5,8,8, 4,25,44,44, 0,30, ArcCut(12,41,26,40, -1,7,34,19,22, 20,30)),
    MAUL_RETURN(111, 2,4,4, 7,23,43,44, 3,34, ArcCut(12,39,24,37, -2,2,29,25,21, 20,29)),

    // A deeper windup twists over the rear leg. The lamp and the loose
    // pleat trail the diagonal counter through its lowest contact.
    ANVIL_TURN(112, -6,-1,0, 6,21,44,39, 6,28, ArcCut(11,36,22,31, -5,-8,22,24,19, 21,22)),
    ANVIL_CHOP(113, 0,-1,-1, 7,25,42,44, 2,26, ArcCut(14,33,26,34, 0,-5,21,17,23, 23,23)),
    ANVIL_CRUSH(114, 5,7,7, 4,25,40,44, 0,25, ArcCut(12,39,26,38, 0,3,31,12,24, 21,25)),
    ANVIL_RELEASE(115, 3,5,6, 5,24,43,44, 0,34, ArcCut(11,40,25,39, -2,6,33,22,21, 19,29)),

    // The spell has already left the fingers. Snap the palm open, take
    // the recoil on the rear heel, then curl the hand back into the cuff.
    CAST_0(116, 1,3,3, 5,25,41,44, 0,24, ArcCut(12,36,26,37, 0,0,24,14,23)),
    CAST_1(117, -1,0,0, 6,25,43,44, 0,21, ArcCut(11,36,24,36, -1,-2,24,10,22)),
    CAST_2(118, -4,1,2, 6,24,44,41, 3,24, ArcCut(9,38,22,33, -3,-2,27,12,18)),
    CAST_3(119, -3,3,4, 6,23,44,43, 5,31, ArcCut(10,39,22,36, -3,-1,29,18,18)),
    CAST_4(120, -1,2,2, 8,23,44,44, 4,33, ArcCut(12,38,24,37, -2,1,29,25,19)),
    CAST_5(121, 0,1,1, 10,22,44,44, 3,31, ArcCut(13,37,23,36, -1,0,27,27,21)),

    // Channel with a higher, sustained wrist. The leading knee floats
    // free, then the boot plants before the weight of the staff returns.
    CHANNEL_0(122, -2,-1,0, 7,25,43,44, 0,26, ArcCut(13,36,25,35, 0,-5,22,16,23)),
    CHANNEL_1(123, -4,-2,-1, 7,25,44,42, 1,22, ArcCut(11,35,24,34, -1,-6,21,12,22)),
    CHANNEL_2(124, -5,-2,0, 7,23,44,38, 2,19, ArcCut(10,36,24,31, -2,-6,22,8,21)),
    CHANNEL_3(125, -4,0,1, 7,24,44,41, 3,22, ArcCut(10,37,25,33, -1,-4,24,10,21)),
    CHANNEL_4(126, -2,3,4, 7,25,44,44, 2,28, ArcCut(11,39,26,38, 0,-3,27,16,22)),
    CHANNEL_5(127, 0,1,1, 9,23,44,44, 3,32, ArcCut(13,37,24,36, 0,-2,26,24,22)),

    // Pull one boot free before pushing the next knee forward. The other
    // sole travels 17 texels along the bed. Never suspend both at once.
    WADE_0(128, 1,1,1, 7,24,44,44, 1,20, ArcCut(12,36,25,36, 0,-4,24,11,22)),
    WADE_1(129, 1,2,2, 6,20,39,44, 0,18, ArcCut(14,34,24,37, 0,-3,26,10,22)),
    WADE_2(130, 0,0,0, 14,15,34,44, 0,17, ArcCut(22,29,21,36, 0,-4,24,8,21)),
    WADE_3(131, -1,-1,-1, 23,11,38,44, 1,18, ArcCut(24,31,18,35, -1,-5,22,9,20)),
    WADE_4(132, 0,1,1, 24,7,44,44, 2,21, ArcCut(24,35,15,36, -1,-5,22,12,20)),
    WADE_5(133, 1,2,2, 20,6,44,39, 2,22, ArcCut(21,37,16,34, 0,-4,24,14,21)),
    WADE_6(134, 0,0,0, 15,14,44,34, 1,21, ArcCut(16,36,25,29, 0,-6,21,12,23)),
    WADE_7(135, -1,-1,-1, 11,23,44,38, 0,19, ArcCut(14,35,26,31, 0,-6,21,9,22)),

    // Balance on a broad stance. On the way down the lifted lamp and
    // the loose end of the hood float up before the reaching foot.
    WATER_IDLE_0(136, 0,1,1, 9,22,44,44, 2,22, ArcCut(13,36,24,36, 0,-3,25,13,21)),
    WATER_IDLE_1(137, -1,0,0, 9,22,44,44, 1,20, ArcCut(14,35,23,36, -1,-4,23,11,21)),
    WATER_RISE(138, -1,-1,-1, 7,20,41,33, 1,22, ArcCut(13,34,25,28, -1,-6,20,15,22)),
    WATER_FALL(139, 1,2,1, 9,24,38,42, 0,16, ArcCut(15,33,25,35, 0,-5,22,7,23)),

    // Catch the rushing target just behind the socket. Drive off the
    // rear boot, let the shaft run back through the hands, then lift
    // the point clear. The off hand is a dozen pixels down the shaft.
    SHORT_0(140, 2,2,2, 6,24,44,43, 4,33, ArcCut(12,37,25,34, -3,1,28,17,19, 12,27)),
    SHORT_1(141, 5,5,5, 4,25,41,44, 2,33, ArcCut(13,36,27,36, 0,4,30,23,23, 15,28)),
    SHORT_2(142, 4,7,7, 4,25,43,44, 1,30, ArcCut(12,39,27,39, -1,6,33,14,21, 14,28)),
    SHORT_3(143, 0,5,5, 5,25,44,44, 2,31, ArcCut(10,38,24,39, -6,4,33,11,17, 9,27)),
    SHORT_4(144, -4,2,2, 6,23,44,41, 4,34, ArcCut(10,38,22,34, -8,1,30,17,15, 8,29)),
    SHORT_5(145, -1,0,1, 8,22,44,44, 3,26, ArcCut(12,37,24,36, -3,-2,25,23,19, 15,30)),

    // The two gloves trade the high ring. As the elbow drives down the
    // near leg extends and the other heel folds up behind the belt.
    HIGH_REACH_0(146, -4,-1,-1, 10,22,43,36, 6,30, ArcCut(15,34,25,29, 0,-19,14,24,26, 24,17)),
    HIGH_PULL_0(147, -2,2,2, 7,22,37,42, 5,28, ArcCut(12,35,23,33, 1,-11,20,17,26, 24,22)),
    HIGH_REACH_1(148, -5,-1,-1, 12,20,36,43, 8,27, ArcCut(20,28,21,35, -1,-20,13,14,25, 24,16)),
    HIGH_PULL_1(149, -3,3,3, 9,22,42,37, 6,31, ArcCut(14,36,26,31, 0,-10,21,20,25, 25,23)),

    // Free hang, then a hard tuck. The legs travel ahead of the hips
    // while the loose end of the scarf and the lantern trail behind.
    HIGH_SWING_0(150, -4,0,0, 10,22,43,38, 6,31, ArcCut(14,35,24,32, -1,-17,15,26,25, 24,17)),
    HIGH_SWING_1(151, -3,1,1, 13,24,42,40, 7,32, ArcCut(16,34,26,34, 0,-15,16,23,26, 24,19)),
    HIGH_TUCK_0(152, -4,2,1, 11,23,39,33, 4,28, ArcCut(17,33,26,27, 1,-16,17,17,26, 25,18)),
    HIGH_TUCK_1(153, -6,3,1, 14,25,36,31, 3,25, ArcCut(20,29,26,25, 1,-14,19,12,26, 25,19)),

    // Gather the loose bight or set both heels against the pull.
    HIGH_COIL_0(154, -3,1,1, 9,20,42,40, 6,29, ArcCut(13,35,24,32, 0,-13,18,24,26, 25,21)),
    HIGH_COIL_1(155, -4,2,2, 8,22,41,39, 5,30, ArcCut(12,36,25,32, -1,-10,21,26,25, 24,22)),
    HIGH_BRACE_0(156, -3,2,3, 7,24,44,44, 6,33, ArcCut(12,38,23,37, 1,-15,17,23,27, 25,19)),
    HIGH_BRACE_1(157, -5,4,5, 5,25,44,44, 4,32, ArcCut(10,40,21,38, 1,-12,20,19,27, 25,22)),

    // The sweep opens with the point already across the incoming path.
    // Turn on the trailing heel, gather the point beneath the knuckles,
    // then step out. Only a returned bolt snaps the arm back up (6–7).
    SILK_0(158, -2,1,1, 8,23,44,41, 3,29, ArcCut(12,36,24,33, 0,-2,26,21,19)),
    SILK_1(159,  3,3,3, 5,25,42,44, 1,28, ArcCut(12,37,27,35, 1,1,24,15,20)),
    SILK_2(160,  5,5,5, 4,25,41,44, 0,25, ArcCut(11,36,27,38, 1,5,27,10,21)),
    SILK_3(161,  3,7,6, 4,25,44,44, 1,30, ArcCut(11,39,26,39, -2,7,33,13,19)),
    SILK_4(162, -1,4,4, 7,25,44,42, 4,34, ArcCut(13,38,23,35, -5,4,32,20,15)),
    SILK_5(163, -1,1,1, 9,22,44,44, 3,31, ArcCut(13,37,24,36, -2,0,28,24,19)),
    SILK_6(164,  1,2,2, 4,25,42,44, 0,31, ArcCut(12,35,27,37, 1,-1,24,19,21)),
    SILK_7(165, -4,-1,0, 7,24,44,39, 4,33, ArcCut(11,37,22,32, -1,-3,26,25,20)),

    // Twin knives. Trade the lead shoulder beneath the crossed points.
    // Both hands are free of the belt lantern throughout the turn.
    CROSS_0(166, -3,4,3, 8,22,44,40, 6,33, ArcCut(12,37,22,33, -4,4,31,23,16, 4,22)),
    CROSS_1(167,  3,5,4, 4,25,41,44, 2,31, ArcCut(11,36,27,37, 1,3,27,11,21, 7,17)),
    CROSS_2(168, -1,6,5, 6,24,44,44, 3,34, ArcCut(10,39,26,38, 1,-16,20,16,28, 8,8)),
    CROSS_3(169,  4,4,4, 4,25,42,44, 1,20, ArcCut(12,36,27,37, -17,7,30,8,16, 28,23)),
    CROSS_4(170, -3,2,2, 7,23,44,39, 4,32, ArcCut(13,37,22,32, -1,5,30,20,19, 26,16)),
    CROSS_5(171,  0,1,1, 9,22,44,44, 6,32, ArcCut(14,37,24,36, -1,1,28,24,20, 5,26)),

    // One tile per turn. The planted palm and supporting boot move
    // back four texels per beat. Keep weight on at least one sole.
    LOW_0(172, 5,13,10, 7,23,44,44, 1,32, ArcCut(14,41,24,35,  1,19,36,25,27)),
    LOW_1(173, 4,14,11, 8,19,42,44, 0,30, ArcCut(14,41,23,36, -3,19,37,24,27)),
    LOW_2(174, 3,13,10,12,15,40,44, 0,27, ArcCut(20,38,20,39, -7,19,35,21,25)),
    LOW_3(175, 3,11, 9,20,11,42,44, 1,26, ArcCut(25,34,16,40, -9,14,34,19,22)),
    LOW_4(176, 4,10, 8,23, 7,44,44, 3,27, ArcCut(25,34,14,41, -4,11,35,21,18)),
    LOW_5(177, 5,11, 9,19, 8,44,42, 4,29, ArcCut(22,36,15,40, -1, 9,36,24,20)),
    LOW_6(178, 4,11, 9,15,12,44,40, 3,32, ArcCut(21,38,21,36,  1,11,35,27,22)),
    LOW_7(179, 4,12,10,11,20,44,42, 2,34, ArcCut(15,41,24,34,  1,16,35,28,26)),
    LOW_REST(180,    5,14,11, 7,21,44,44, 1,34, ArcCut(13,41,24,36,  0,19,36,28,27)),
    LOW_IN(181,      5,12,10, 7,21,44,44, 2,33, ArcCut(13,41,24,35, -1,18,35,29,27)),
    LOW_LISTEN(182,  4, 8, 8, 7,21,44,44, 3,30, ArcCut(13,40,24,34, -3,13,35,30,21)),
    LOW_RELEASE(183, 3, 5, 4, 8,22,44,44, 3,31, ArcCut(13,38,24,35, -2, 7,31,29,20)),

    // Pay out, load the cane and cast. One hand steers above the
    // spool. The other keeps the heel of the rod against the coat.
    TIDE_0(184, -2,2,2, 8,22,44,44, 4,32, ArcCut(12,37,24,36, -1,-3,25,22,19, 20,27)),
    TIDE_1(185, -5,-1,0, 7,23,44,40, 6,33, ArcCut(11,37,21,33, 0,-9,22,27,23, 26,23)),
    TIDE_2(186,  1,1,1, 6,24,43,44, 2,33, ArcCut(14,37,26,34, 1,-2,23,18,22, 21,26)),
    TIDE_3(187,  4,5,5, 4,25,41,44, 0,30, ArcCut(13,38,27,37, 1, 4,26,10,23, 20,29)),
    // Let the wrists rise and fall slowly. Keep the feet anchored
    // and let the scarf tip lag one beat behind the shoulders.
    TIDE_4(188, 1,2,2, 8,23,44,44, 3,30, ArcCut(13,37,24,36, 0, 0,26,24,22, 21,30)),
    TIDE_5(189, 0,1,1, 8,23,44,44, 4,31, ArcCut(13,37,24,36, -1,-1,25,25,21, 20,29)),
    TIDE_6(190, 0,0,0, 8,23,44,44, 5,31, ArcCut(13,37,24,36, 0,-2,24,27,21, 21,28)),
    TIDE_7(191, 1,1,1, 8,23,44,44, 4,30, ArcCut(13,37,24,36, 0,-1,25,26,22, 21,29)),
    // The float pulls first. Brace the front knee, reel back through
    // the shoulder, then give the flexed tip room to come forward.
    TIDE_8(192,  4,5,5, 6,25,43,44, 1,28, ArcCut(12,38,27,38, 1, 3,29,15,22, 21,31)),
    TIDE_9(193,  0,4,4, 6,25,44,44, 2,32, ArcCut(10,39,25,37, 0, 0,28,19,20, 22,31)),
    TIDE_10(194,-5,1,1, 6,24,44,42, 6,33, ArcCut(10,37,22,33, -1,-5,25,28,21, 24,27)),
    TIDE_11(195,-2,3,3, 7,24,44,44, 5,32, ArcCut(12,38,24,36, 0,-1,26,24,21, 22,30)),

    // Already looking into the turn. Catch the old momentum on the
    // outside boot, sink onto that knee, then push through the instep.
    PIVOT_0(196, -3,1,2, 12,24,44,40, 5,30, ArcCut(12,38,23,33, -2,-2,26,19,20)),
    PIVOT_1(197, -1,5,5,  9,19,44,39, 6,33, ArcCut(11,40,24,35,  0,-1,29,21,21)),
    PIVOT_2(198,  3,4,4,  4,23,44,42, 2,31, ArcCut(13,39,26,35,  1,-1,28,12,23)),
    PIVOT_3(199,  2,2,2,  4,24,39,44, 0,26, ArcCut(12,36,26,36,  1,-2,25,16,21)),

    // Brake over the leading foot. The lantern swings past the hips,
    // then finds its resting height one beat after the shoulders.
    PIVOT_4(200, -4,1,1,  5,25,42,44, 1,26, ArcCut(11,36,22,36,  1,-1,24,14,23)),
    PIVOT_5(201, -2,4,4,  8,24,44,44, 5,32, ArcCut(12,39,24,38,  0,-1,28,11,22)),
    PIVOT_6(202,  1,2,2, 11,22,44,43, 6,31, ArcCut(15,38,25,36, -1,-2,26,19,21)),
    PIVOT_7(203,  0,0,0, 11,21,44,44, 4,30, ArcCut(14,36,23,36,  1,-1,25,24,22)),

    // The leading knee clears the coat before the first long stride.
    // Roll onto the other foot and lift the spent heel into the run.
    PIVOT_8(204,  2,3,3, 11,19,44,42, 4,32, ArcCut(15,38,23,36,  0,-1,27,25,20)),
    PIVOT_9(205,  3,5,4,  7,20,44,38, 2,29, ArcCut(14,39,26,33,  1,-2,28,21,22)),
    PIVOT_10(206, 4,3,2,  4,25,44,41, 0,25, ArcCut(12,37,27,33,  1,-2,25,15,22)),
    PIVOT_11(207, 2,1,1,  5,22,38,44, 0,24, ArcCut(13,35,25,36,  0,-2,24,18,21)),

    // Already released. Unwind the shoulder over the posted foot,
    // roll the fingers down and let the wrist fall past the belt.
    RECURVE_0(208, -4,-1,0,  7,23,44,40, 5,32, ArcCut(10,37,23,32,  1,-18,16,23,26)),
    RECURVE_1(209, -2, 1,1,  5,25,43,44, 2,31, ArcCut(12,37,26,35,  1,-11,20,17,25)),
    RECURVE_2(210,  1, 3,3,  4,25,39,44, 0,27, ArcCut(12,37,27,37,  1,  0,23,11,24)),
    RECURVE_3(211,  3, 6,5,  5,25,41,44, 1,29, ArcCut(13,39,27,38,  0,  8,29,15,21)),

    // Track the return with the glove spread. Only on a paid catch
    // do the fingers close and the elbow fold into a high guard.
    RECURVE_4(212,  1, 3,3,  7,24,44,44, 3,33, ArcCut(12,38,25,37,  0,  2,29,22,21)),
    RECURVE_5(213, -2, 1,1,  7,24,44,44, 5,32, ArcCut(11,37,24,36,  1, -6,24,26,24)),
    RECURVE_6(214, -5, 0,1,  6,24,44,41, 6,29, ArcCut(10,37,22,34,  1,-12,21,14,26)),
    RECURVE_7(215, -3, 2,3,  7,23,44,44, 4,31, ArcCut(11,38,23,37,  0, -6,26,19,24)),

    // The far wrist lifts first. Plant both feet while leaning out over
    // the near boot. The flame clears the scarf at full extension.
    TALLOW_0(216,-2, 2,2, 11,21,44,44, 3,31, ArcCut(13,37,21,37, 1,-1,26,21,21)),
    TALLOW_1(217,-2, 3,3, 11,21,44,44, 1,27, ArcCut(14,38,22,38, 1,-1,27,18,22)),
    TALLOW_2(218,-2, 1,1, 11,21,44,44, 0,22, ArcCut(14,36,23,36, 1,-1,26,14,23)),
    TALLOW_3(219,-3,-1,0, 11,21,44,44, 0,17, ArcCut(13,36,22,36, 0,-1,25,19,23)),
    TALLOW_4(220,-3,-2,-1,11,21,44,44, 0,13, ArcCut(12,35,22,36, 0,-2,24,22,22)),
    TALLOW_5(221,-2,-1,0, 11,21,44,44, 0,14, ArcCut(13,36,22,36, 1,-1,25,23,23)),

    // Lastwick. The unarmed palm breaks the fall. The cage reaches the
    // floor before the chin. On return the near knee bears the first lift.
    LASTWICK_0 (222,-4, 0, 1,10,22,44,39, 1,24, ArcCut(12,36,22,32, -2,-8,21,24,22)),
    LASTWICK_1 (223,-2, 4, 4, 9,24,44,44, 0,28, ArcCut(12,38,22,35,  0, 1,28,19,22)),
    LASTWICK_2 (224, 1,10, 8, 6,24,42,44, 0,34, ArcCut(13,42,24,35,  1,10,33,17,23)),
    LASTWICK_3 (225, 4,16,12, 4,22,44,44, 1,37, ArcCut(13,42,21,38,  1,19,36,21,25)),
    LASTWICK_4 (226, 6,22,13, 4,16,44,44, 3,37, ArcCut(11,42,17,42,  0,19,41,27,22)),
    LASTWICK_5 (227, 6,28,14, 3,13,44,44, 5,37, ArcCut(10,42,16,42, -3,19,42,36,17)),

    LASTWICK_6 (228, 5,20,13, 4,19,44,44, 4,37, ArcCut(12,42,20,38, -1,19,40,30,21)),
    LASTWICK_7 (229, 2,14,11, 5,23,44,44, 1,34, ArcCut(13,42,23,35,  1,19,36,31,26)),
    LASTWICK_8 (230, 1,10, 8, 6,24,42,44, 0,28, ArcCut(13,42,23,33, -3, 8,33,32,21)),
    LASTWICK_9 (231,-1, 6, 5, 7,23,41,44, 1,22, ArcCut(12,38,23,34, -5, 5,28,30,20)),
    LASTWICK_10(232,-2, 1, 1, 9,22,44,44, 0,20, ArcCut(12,36,22,36, -6,-3,25,27,22)),
    LASTWICK_11(233, 0, 0, 0,11,21,44,44, 2,27, ArcCut(12,35,21,35, -1, 3,26,24,22)),

    // Shearlight. Rise on the planted toe, pull the shelf down, then
    // shelter the ember against the coat while meeting the other hand.
    SHEAR_0(234, 0, 1, 2, 10,22,44,44, 3,29, ArcCut(12,37,22,36, -1, -4,25,23,22)),
    SHEAR_1(235,-2,-1, 0,  9,23,44,44, 2,30, ArcCut(11,36,22,35,  1,-12,21,25,26)),
    SHEAR_2(236,-2,-2,-2,  8,23,40,44, 2,31, ArcCut(12,33,22,34,  1,-17,15,27,27)),
    SHEAR_3(237,-2,-1, 0,  7,23,42,44, 1,31, ArcCut(11,34,23,35,  1,-13,19,25,27)),
    SHEAR_4(238,-3, 1, 2,  8,23,44,44, 1,30, ArcCut(11,37,23,36, -1, -7,24,20,25)),
    SHEAR_5(239,-1, 3, 3,  9,22,44,44, 2,28, ArcCut(12,38,22,37,-10, -1,29,18,24)),
    SHEAR_6(240, 0, 4, 3, 10,22,44,44, 5,27, ArcCut(12,37,21,37,-17,  2,29,21,20)),
    SHEAR_7(241,-1,-1, 0, 11,21,44,44, 1,15, ArcCut(12,35,21,35,-14, -2,26,25,20)),

    // Slipwake, one exposure per LEV1 age. Leave the rear boot on the
    // ground through the drive. The lead sole takes over on the bank,
    // then the trailing boot scuffs back down during the recovery.
    SLIP_0 (242,-2, 3,3,10,20,44,44, 4,32, ArcCut(13,38,22,37, -1, 0,30,25,21)),
    SLIP_1 (243, 0, 8,6, 8,16,44,42, 3,31, ArcCut(14,40,22,35, -2, 3,33,22,19)),
    SLIP_2 (244, 4,10,7, 5,18,44,39, 1,28, ArcCut(12,39,24,33,  0, 6,35,18,21)),
    SLIP_3 (245, 6,11,8, 3,23,44,41, 0,24, ArcCut(10,40,26,34,  1, 7,35,15,23)),
    SLIP_4 (246, 6,12,8, 3,25,42,44, 0,21, ArcCut(11,40,26,37,  1, 9,35,13,24)),
    SLIP_5 (247, 5,11,8, 5,24,39,44, 0,20, ArcCut(12,39,25,38,  1,10,36,12,22)),
    SLIP_6 (248, 3, 9,7, 7,23,38,44, 1,22, ArcCut(14,38,25,37,  0, 8,34,14,21)),
    SLIP_7 (249, 0, 7,6, 9,22,40,44, 2,25, ArcCut(16,37,24,36,  0, 5,33,18,20)),
    SLIP_8 (250,-2, 5,5, 8,22,42,44, 4,29, ArcCut(14,37,23,36,  1, 1,30,22,23)),
    SLIP_9 (251,-1, 2,2, 8,22,44,44, 5,31, ArcCut(12,37,23,35,  0,-2,28,25,23)),
    SLIP_10(252, 0, 0,0,10,21,44,44, 4,30, ArcCut(12,36,22,35, -1,-1,27,24,21)),

    // Highstep. The leading sole reaches the lip even when the body
    // stops just short of its centre. Pull the far boot under the hip
    // as the torso comes up. The lamp hangs back through the crest.
    HIGH_0(253, 4, 5,4,  5,25,41,44, 2,27, ArcCut(11,38,26,35,  1, 0,29,17,23)),
    HIGH_1(254, 3, 7,5,  4,25,37,44, 1,24, ArcCut(12,36,26,33,  1, 0,31,14,23)),
    HIGH_2(255, 4, 5,4,  5,24,34,44, 0,21, ArcCut(14,34,26,32,  1, 0,29,12,22)),
    HIGH_3(256, 3, 2,2,  7,23,35,44, 0,20, ArcCut(16,33,25,33,  0,-1,27,13,21)),
    HIGH_4(257, 0,-1,0,  9,22,38,44, 1,22, ArcCut(17,34,24,34,  1,-2,26,17,20)),
    HIGH_5(258, 0,-2,-1,12,21,42,44, 2,26, ArcCut(16,35,23,35,  1,-2,25,21,19)),
    HIGH_6(259,-1, 1,1, 12,21,44,44, 4,30, ArcCut(15,37,23,36,  0,-1,28,25,21)),
    HIGH_7(260, 0, 0,0, 11,21,44,44, 4,31, ArcCut(13,36,22,35,  1, 0,27,23,22)),

    // The hook drops behind its catch before the weight shifts to the
    // rear boot. Both soles stay in place as the haft slides through.
    SNARE_0(261, 2, 0,0,  5,24,44,44, 2,31, ArcCut(11,35,24,34, 1, 1,23,20,23,18,29)),
    SNARE_1(262, 5, 4,3,  5,24,44,44, 1,32, ArcCut(14,36,26,36, 1, 3,26,14,24,18,28)),
    SNARE_2(263, 2, 6,5,  5,24,44,44, 0,31, ArcCut(12,39,26,37,-1, 4,31,11,21,16,27)),
    SNARE_3(264,-4, 3,2,  5,24,44,44, 1,35, ArcCut( 7,37,22,36,-4, 1,31,17,17,13,27)),
    SNARE_4(265,-1,-1,0,  5,24,44,44, 1,33, ArcCut( 9,35,21,35,-2,-2,28,24,19,16,28)),

    // The recovery crosses the collar as the kicking leg gathers.
    // Only the deep-water sample frees the hand and floats the pack.
    SWIM_0 (266, 0, 1, 1,  5,19,36,40, 1,21, ArcCut(14,33,23,31, -1, -4,25,15,22)),
    SWIM_1 (267,-2, 0, 0,  4,15,37,39, 1,23, ArcCut(13,32,24,31,  1,-11,20,16,26)),
    SWIM_2 (268,-3,-1,-1,  6,19,41,40, 1,26, ArcCut(12,34,23,32,  0,-20,13,20,25)),
    SWIM_3 (269,-3,-2,-1, 11,22,43,42, 2,29, ArcCut(13,34,19,34,  1,-17,15,21,26)),
    SWIM_4 (270,-1,-1, 0, 14,19,41,43, 2,28, ArcCut(13,34,20,35,  1, -3,23,19,25)),
    SWIM_5 (271, 1, 1, 1, 10,21,37,42, 1,25, ArcCut(16,32,21,34, -2,  7,27,16,22)),

    // The sash streams up over the shoulder on the dive. Knees fold
    // forward before the extended rear foot drives away from the surface.
    SWIM_6 (272, 2, 4, 2,  7,17,38,41, 1,18, ArcCut(15,35,24,33,  0,  2,28,11,21)),
    SWIM_7 (273, 4, 7, 4,  4,15,33,40, 1,14, ArcCut(12,36,22,34,  1,  8,28, 8,25)),
    SWIM_8 (274, 5, 9, 5,  3,12,29,40, 2,12, ArcCut(11,35,19,37,  1, 15,33, 7,24)),
    SWIM_9 (275, 4, 8, 4,  5,13,33,42, 3,11, ArcCut(11,36,20,37, -3, 14,32, 6,26)),
    SWIM_10(276, 2, 5, 3,  9,16,39,43, 3,13, ArcCut(14,35,22,36, -2, 11,31, 8,23)),
    SWIM_11(277, 1, 3, 2, 11,20,40,42, 2,16, ArcCut(16,33,24,34,  0,  6,28,10,22)),

    // The Crown stag moves through a fixed rein hand and stirrup.
    // Rise off the cantle, then let the knees take the landing.
    BRIDLE_0 (278, 0, 0, 0, 15,20,37,40, 3,28, ArcCut(18,30,23,32,-2,-1,25,24,20)),
    BRIDLE_1 (279, 0,-1,-1, 15,20,36,40, 3,27, ArcCut(18,29,23,31,-2,-1,24,23,20)),
    BRIDLE_2 (280,-1,-1,-1, 14,20,36,40, 2,27, ArcCut(17,29,23,31,-2,-1,24,21,19)),
    BRIDLE_3 (281,-1, 0, 0, 14,20,37,40, 2,28, ArcCut(17,30,24,32,-2,-1,25,22,19)),
    BRIDLE_4 (282, 1, 1, 1, 14,20,38,40, 3,29, ArcCut(17,31,25,33,-2,-1,26,20,21)),
    BRIDLE_5 (283, 2, 0, 0, 14,20,37,40, 2,28, ArcCut(17,30,25,32,-2,-1,25,18,22)),
    BRIDLE_6 (284, 2,-1,-1, 13,20,36,40, 2,27, ArcCut(16,29,24,31,-2,-1,24,16,22)),
    BRIDLE_7 (285, 1,-2,-2, 12,20,35,40, 1,26, ArcCut(15,28,23,30,-2,-1,23,15,21)),
    BRIDLE_8 (286, 0,-1,-1, 12,20,36,40, 1,27, ArcCut(15,28,23,30,-2,-1,24,17,20)),
    BRIDLE_9 (287, 0, 0, 0, 13,20,37,40, 2,28, ArcCut(16,29,24,31,-2,-1,25,19,20)),
    BRIDLE_10(288, 1, 1, 0, 14,20,38,40, 2,29, ArcCut(17,30,25,32,-2,-1,26,21,21)),
    BRIDLE_11(289, 2, 2, 1, 15,20,38,40, 3,29, ArcCut(18,31,25,33,-2,-1,26,19,22)),
    BRIDLE_12(290, 3,-1,-2, 11,20,35,40, 1,26, ArcCut(14,28,24,30,-2,-1,23,14,22)),
    BRIDLE_13(291, 2,-2,-2, 12,20,34,40, 2,25, ArcCut(15,28,23,30,-2,-1,22,12,21)),
    BRIDLE_14(292,-1, 0, 0, 16,20,37,40, 3,28, ArcCut(19,30,25,32,-2,-1,25,11,19)),
    BRIDLE_15(293, 3, 3, 2, 16,20,39,40, 3,30, ArcCut(19,32,26,34,-2,-1,27,16,22)),

    // Tuck the tip under the antlers and brace through the stirrup.
    // Contact is already resolved. The hand comes back on recovery.
    COURSER_0(294,3, 1,1,12,20,37,40, 2,29,ArcCut(16,30,26,33, 1,1,26,13,23)),
    COURSER_1(295,3, 2,2,13,20,38,40, 2,30,ArcCut(16,31,26,34, 0,2,27,16,22)),
    COURSER_2(296,2, 1,1,14,20,37,40, 3,29,ArcCut(18,31,25,33,-1,2,26,19,21)),
    COURSER_3(297,1, 0,0,15,20,36,40, 3,28,ArcCut(18,30,24,32,-3,1,25,21,19)),
    COURSER_4(298,0,-1,0,14,20,37,40, 2,27,ArcCut(17,30,23,32,-4,0,24,19,18)),

    // A sprint traverses the same twelve phase bins as RUN. Four
    // support drawings move that boot backwards across the floor,
    // followed by two in flight. The other leg is six bins ahead.
    WINDRUN_0 (299,4,-1, 0,  5,22,35,44, 1,24, ArcCut(15,31,23,35,-3, 1,27,14,17)),
    WINDRUN_1 (300,5, 1, 2,  7,18,33,44, 0,22, ArcCut(19,30,22,34,-2, 1,29,12,18)),
    WINDRUN_2 (301,5, 2, 3, 12,15,32,44, 0,21, ArcCut(23,29,19,35,-1, 1,29,11,19)),
    WINDRUN_3 (302,4, 0, 1, 17,11,35,44, 1,22, ArcCut(25,29,15,36, 0, 0,28,13,21)),
    WINDRUN_4 (303,3,-1,-1, 22, 4,37,40, 2,24, ArcCut(26,31,12,34, 1,-1,25,16,22)),
    WINDRUN_5 (304,3,-2,-2, 25, 4,42,36, 4,25, ArcCut(25,33,11,32, 2,-2,22,18,23)),
    WINDRUN_6 (305,4,-1, 0, 22, 5,44,35, 6,25, ArcCut(23,35,15,31, 2,-2,23,17,23)),
    WINDRUN_7 (306,5, 1, 2, 18, 7,44,33, 6,24, ArcCut(22,34,19,30, 1,-1,25,15,22)),
    WINDRUN_8 (307,5, 2, 3, 15,12,44,32, 5,23, ArcCut(19,35,23,29, 0, 0,27,12,20)),
    WINDRUN_9 (308,4, 0, 1, 11,17,44,35, 3,26, ArcCut(15,36,25,29,-1, 1,28,10,18)),
    WINDRUN_10(309,3,-1,-1,  4,22,40,37, 1,27, ArcCut(12,34,26,31,-2, 1,27,11,16)),
    WINDRUN_11(310,3,-2,-2,  4,25,36,42, 0,26, ArcCut(11,32,25,33,-3, 1,26,13,16)),

    // The bright head rings the ground, then rebounds as the knees fold.
    // Keep the lead boot planted as the shoulders roll back for the leap.
    BELLVAULT_0(311, 5,5,6, 4,24,39,44, 1,26, ArcCut(12,36,27,37,  0, 6,33,14,23, 21,28)),
    BELLVAULT_1(312, 5,9,9, 5,24,44,44, 0,29, ArcCut(11,40,27,40, -1, 7,35,12,22, 20,30)),
    BELLVAULT_2(313, 2,8,8, 5,24,44,44, 1,33, ArcCut(10,39,26,39, -3, 7,36,18,20, 18,30)),
    BELLVAULT_3(314,-3,1,2, 7,24,40,44, 2,34, ArcCut(13,34,24,35, -5, 6,29,24,18, 17,33)),
    BELLVAULT_4(315,-2,0,0, 8,24,44,44, 3,31, ArcCut(13,36,23,34, -5, 1,24,21,19, 18,30)),

    // Kestrel. On the rising current the collar leads, the two
    // knees trade the tuck and the lantern hangs back at the crest.
    KESTREL_0(316, 1, 1, 1, 7,22,41,42, 1,25, ArcCut(14,35,23,34, 0, 1,22,14,22)),
    KESTREL_1(317,-1,-1,-1, 6,20,38,43, 2,26, ArcCut(13,32,22,33, 1,-1,20, 9,24)),
    KESTREL_2(318,-2,-2,-2, 8,23,42,36, 3,28, ArcCut(14,34,26,29, 1,-2,18, 5,23)),
    KESTREL_3(319, 0,-1,-1, 9,24,43,39, 1,27, ArcCut(15,35,25,32, 0,-1,21,10,22)),

    // Zenith. Plant the front boot and let the rear heel roll up as the
    // shoulder opens. The strike and its rebound keep one line of sight.
    ZENITH_0(320,-1, 1, 1, 8,23,44,44, 3,29, ArcCut(12,36,23,35, -4,  4,25,17,19)),
    ZENITH_1(321,-3, 4, 4, 8,23,44,44, 2,31, ArcCut(10,37,25,37, -2,  5,29,14,20)),
    ZENITH_2(322,-2, 0, 0, 8,23,44,44, 1,30, ArcCut(13,35,24,34,  1, -7,23,20,25)),
    ZENITH_3(323,-2,-2,-2,10,23,40,44, 1,26, ArcCut(16,32,21,34,  0,-17,15,23,26)),
    ZENITH_4(324,-3,-1,-1, 9,23,42,44, 2,27, ArcCut(14,34,22,35,  1,-12,18,19,26)),
    ZENITH_5(325,-1, 1, 1, 8,23,44,44, 3,30, ArcCut(12,35,24,36, -1, -3,24,16,22)),

    // Crowncut. Heel drive and a rolling shoulder carry the Wire
    // above the brow. Only the returned bolt rocks the front boot free.
    CROWN_0(326,-2, 2, 2, 8,24,44,42, 3,29, ArcCut(12,35,24,34, 0,-2,26,16,20)),
    CROWN_1(327,-3,-1, 0, 5,24,42,44, 1,32, ArcCut(12,34,24,36, 1,-8,20,22,23)),
    CROWN_2(328,-4,-2,-2, 6,24,41,44, 0,30, ArcCut(14,33,22,34, 1,-7,16,24,25)),
    CROWN_3(329,-4, 1, 1, 8,24,44,44, 1,26, ArcCut(13,37,24,35, 0,-5,20,17,23)),
    CROWN_4(330,-2, 3, 3, 8,24,44,42, 3,28, ArcCut(11,37,25,36,-1,-1,24,14,20)),
    CROWN_5(331,-1, 1, 1, 8,23,44,44, 2,30, ArcCut(13,36,24,35,-2, 0,26,21,19)),
    CROWN_6(332,-3,-1,-1, 5,24,41,44, 0,33, ArcCut(14,34,23,36, 1,-6,19,23,24)),
    CROWN_7(333,-4, 2, 2, 7,24,44,39, 2,27, ArcCut(12,37,26,33, 0,-3,23,14,22)),

    // Sounding. Gather over the rear foot, drop the leading shoulder,
    // then roll back on the haft to free the edge from under the boot.
    SOUND_0(334,-1, 1, 1, 8,23,44,44, 3,30, ArcCut(12,35,23,35,-2,-1,26,19,19)),
    SOUND_1(335,-3,-2,-1, 8,23,44,44, 2,32, ArcCut(11,33,21,34, 0,-8,21,23,24)),
    SOUND_2(336, 0, 1, 1, 9,23,42,44, 1,28, ArcCut(14,35,23,36, 1,-2,20,17,22)),
    SOUND_3(337, 2, 5, 4,10,23,40,44, 1,26, ArcCut(16,36,25,37, 1, 4,25,15,23)),
    SOUND_4(338, 2, 4, 3, 9,23,42,44, 2,29, ArcCut(14,37,24,36, 0, 3,29,17,20)),
    SOUND_5(339, 0, 2, 2, 8,23,44,44, 3,32, ArcCut(12,36,22,35,-1, 0,27,21,21)),

    // Leave the lip heel first. The forward boot feels for the lower
    // shelf while the lamp, sleeve and scarf lift behind the shoulder.
    DOWNSTEP_0(340,2,2,1, 5,24,41,44, 2,28, ArcCut(12,36,24,34,-1,-1,27,19,21)),
    DOWNSTEP_1(341,3,3,2, 4,23,36,43, 0,23, ArcCut(13,34,25,35, 0,-2,25,13,23)),

    // A running leap. Carry the thrust of the rear foot through the hip,
    // fold the leg back, then open the front shin to meet the landing.
    // Hold the grip steady while the elbow folds at the crest.
    SAILSTEP_0(342,5, 0, 0, 7,19,43,38, 1,28, ArcCut(11,36,24,31, 2,-3,26,21,22)),
    SAILSTEP_1(343,4,-2,-1, 4,20,40,36, 0,25, ArcCut(10,34,26,29, 1,-3,23,19,23)),
    SAILSTEP_2(344,4,-2,-2, 4,21,36,34, 0,22, ArcCut(11,32,26,26, 1,-3,20,16,23)),
    SAILSTEP_3(345,5,-1,-1, 4,23,34,35, 0,20, ArcCut(12,32,26,27, 2,-3,21,13,24)),
    SAILSTEP_4(346,5, 1, 1, 4,25,35,37, 0,18, ArcCut(12,33,26,29, 2,-3,24,10,24)),
    SAILSTEP_5(347,4, 2, 1, 5,25,37,40, 1,16, ArcCut(12,34,25,32, 1,-2,26, 8,23)),
    SAILSTEP_6(348,3, 2, 2, 7,25,40,43, 1,17, ArcCut(13,35,24,35, 0,-2,27, 9,21)),

    // The wet mantle pulls down on the lamp shoulder. The hood
    // snaps back first, then the scarf and the last bead of water.
    RAINRUFF_0(349,  1, 1, 0, 11,21,44,44, 3,30, ArcCut(13,36,22,36, 0, 0,26,26,21)),
    RAINRUFF_1(350,  2, 2, 1, 11,21,44,44, 2,31, ArcCut(14,37,23,36, 1, 0,26,27,22)),
    RAINRUFF_2(351,  3, 3, 2, 11,21,44,44, 1,30, ArcCut(15,38,24,36, 1,-1,27,23,22)),
    RAINRUFF_3(352, -2,-2,-1, 11,21,44,44, 0,26, ArcCut(12,35,21,36,-1,-3,24,19,20)),
    RAINRUFF_4(353, -3,-1,-1, 11,21,44,44, 2,25, ArcCut(12,35,21,36,-1,-2,25,15,21)),
    RAINRUFF_5(354, -1, 0, 0, 11,21,44,44, 4,28, ArcCut(13,36,22,36, 0,-1,26,20,21));

    val rainruff get()=slot in 349..354
    val rainStep get()=if(rainruff)slot-349 else -1

    val sailstep get()=slot in 342..348
    val sailStep get()=if(sailstep)slot-342 else -1

    val downstep get()=slot in 340..341

    val sounding get()=slot in 334..339
    val soundingStep get()=if(sounding)slot-334 else -1

    val crown get()=slot in 326..333
    val crownStep get()=if(crown)slot-326 else -1

    val zenith get()=slot in 320..325
    val zenithStep get()=if(zenith)slot-320 else -1

    val kestrel get()=slot in 316..319
    val liftStep get()=if(kestrel)slot-316 else -1

    val bellvault get()=slot in 311..315
    val vaultStep get()=if(bellvault)slot-311 else -1

    val windrun get()=slot in 299..310
    val windStep get()=if(windrun)slot-299 else -1


    val courser get()=slot in 294..298
    val chargeStep get()=if(courser)slot-294 else -1

    val bridle get()=slot in 278..293
    val rideStep get()=if(bridle)slot-278 else -1

    val swimming get()=slot in 266..277
    val swimStep get()=if(swimming)slot-266 else -1

    val snare get()=slot in 261..265
    val snareStep get()=if(snare)slot-261 else -1

    val highstep get()=slot in 253..260
    val highStep get()=if(highstep)slot-253 else -1

    val slip get()=slot in 242..252
    val slipStep get()=if(slip)slot-242 else -1

    val shear get()=slot in 234..241
    val shearStep get()=if(shear)slot-234 else -1
    val lastwick get()=slot in 222..233
    val lastStep get()=if(lastwick)slot-222 else -1
    val tallow get()=slot in 216..221

    val archery get()=slot in 66..83
    val recoil get()=if(archery)(slot-66)%6 else -1
    val tilt get()=if(archery)(slot-66)/6-1 else 0

    val working get()=sounding || zenith || slot in 54..65
    val toolStep get()=if(slot in 54..59)slot-54 else -1
    val highline get()=slot in 146..157
    val lineStep get()=if(highline)slot-146 else -1
    // Center of the upper eyelet, from the Hero origin before mirroring.
    val lineX get()=11.5f+handX
    val lineY get()=.5f+handY
    val rope get()=slot in 3..5 || highline
    val spear get()=slot in 48..53
    val combat get()=crown || slot in 6..11 || spear || archery || buckler || hurt || maul || spell || shorthaft || silk || crosscut || recurve || snare || courser
    val gait get()=slot in 18..41 || windrun

    // Surveyor texels before mirroring. Use the same joint for the painted
    // leg and the fitted greave, even when the boot trails the raised knee.
    val strideLean get()=if(airborne) -1 else if(slot in 30..41) 1 else 0
    fun strideHip(near:Boolean)=(if(near)19 else 13)+strideLean
    fun strideKneeX(near:Boolean):Int {
        val foot=if(near)toe else heel
        val lift=44-(if(near)toeY else heelY)
        return ((foot+strideHip(near))/2+2+lift*2/3+if(near)1 else 0).coerceIn(6,26)
    }
    fun strideKneeY(near:Boolean):Int {
        val lift=44-(if(near)toeY else heelY)
        return 36+(chest-lift)/2
    }

    val arcfall get()=slot in 84..93
    val buckler get()=slot in 94..99
    val hurt get()=slot in 100..105
    val maul get()=slot in 106..115 || bellvault
    val maulStep get()=when(slot) {
        in 106..115 -> slot-106
        311 -> 8
        312 -> 4
        313 -> 9
        314 -> 5
        315 -> 0
        else -> -1
    }
    val spell get()=slot in 116..127
    val spellStep get()=if(spell)slot-116 else -1
    val wading get()=slot in 128..139 || swimming
    val wadeStep get()=if(slot in 128..139)slot-128 else -1
    val shorthaft get()=slot in 140..145
    val shortStep get()=if(shorthaft)slot-140 else -1
    val silk get()=slot in 158..165
    val silkStep get()=if(silk)slot-158 else -1
    val crosscut get()=slot in 166..171
    val crossStep get()=if(crosscut)slot-166 else -1
    val lowstep get()=slot in 172..183
    val lowStep get()=if(lowstep)slot-172 else -1
    val tidehand get()=slot in 184..195
    val tideStep get()=if(tidehand)slot-184 else -1
    val pivot get()=slot in 196..207
    val pivotStep get()=if(pivot)slot-196 else -1
    val recurve get()=slot in 208..215
    val recurveStep get()=if(recurve)slot-208 else -1
    val landing get()=slot in 91..93
    val airborne get()=sailstep || downstep || kestrel || swimming || slot in 42..47 || slot in 84..90 || this==WATER_RISE || this==WATER_FALL || lineStep in 0..9
    // Oppose the near knee with a backswing. The two suspension frames
    // raise both soles without changing the simulated floor or collider.
    val suspension get()=this==RUN_5 || this==RUN_11 || windStep in 4..5 || windStep in 10..11
    val handX get()=arc?.handX ?: if(archery) when(recoil) {
        1,3 -> -1
        2 -> -2
        else -> 0
    } else when(this) {
        HIGH_TOOL -> -3
        LIFT_TOOL,TUCK_TOOL,CUP,REACH_UP -> -4
        SET_POINT -> -5
        POISE,GATHER -> -3
        DRAW_BACK -> -1
        RUN_0,RUN_1,RUN_11 -> -4
        STEP_0,STEP_1,STEP_11,RUN_2,RUN_10 -> -3
        RUN_3,RUN_9,STEP_2,STEP_10,STOOP -> -2
        STEP_3,STEP_9,RUN_4,RUN_8,INHALE,RELEASE,PLUNGE -> -1
        else -> 0
    }
    val alive get()=rainruff || sailstep || downstep || kestrel || windrun || slot in 12..47 || arcfall || wading || pivot || tallow || highstep
    val dodge get()=slot in 6..8
    fun facesLeft(facing:Boolean,field:LeviathanScene?)=if(!dodge) facing else when(field?.evadeDirection) {
        -1 -> true
        1 -> false
        else -> facing
    }
    val guard get()=this==DEFLECT || this==BRACE || buckler
    // Vertical displacement of the weapon pivot, independent of the
    // shoulder. Long weapons must clear the same ground as the boots.
    val handY get()=arc?.handY ?: if(archery) (if(tilt<0)-5 else tilt*4)+when(recoil) {
        1,2 -> -1
        4,5 -> 1
        else -> 0
    } else when(this) {
        COIL -> 1
        DRIVE -> 3
        SKID -> 1
        DEFLECT -> -2
        LIFT_TOOL -> -4
        HIGH_TOOL -> -10
        CAST_TOOL -> -7
        BITE_TOOL -> 2
        LOW_TOOL,SET_LOW -> 8
        TUCK_TOOL,RELEASE_LOW -> 4
        CUP -> 2
        REACH_UP -> -3
        SET_HIGH -> -11
        RELEASE_HIGH -> -7
        SET_POINT -> -1
        POISE -> -2
        FLECHE,EXTEND -> 1
        LUNGE -> -1
        else -> if(alive) chest.coerceIn(-1,1) else 0
    }
    val low get()=slot in 0..2 || lowstep

    companion object {
        // Rust places a grounded body 0.72 tiles above the floor. Standing,
        // walking, working and landing soles end just after texel 45. Align
        // that edge to the same floored row as the Vulkan terrain instances.
        fun plantedY(center:Float,origin:Float,unit:Float,localY:Double,frame:Int):Float {
            if(frame in 12..13 || frame in 18..21) return center
            val feet=localY+.72
            val row=kotlin.math.round(feet)
            // A 0.018 gravity tick is swept in four substeps. A settled
            // sole can stop just under 0.0045 tiles short of the grid.
            if(kotlin.math.abs(feet-row)>.0046) return center
            return kotlin.math.floor(origin+row.toFloat()*unit)-unit*(22f/32f)
        }

        /** A paid-out, released or absent line cannot play a pull stroke.
         * Attack, guard and travel poses only use published observations. */
        fun choose(s:RootsPanel?,grounded:Boolean,editing:Boolean,moving:Boolean,tick:Long,animate:Boolean,
                   field:LeviathanScene?=null,wild:IntArray?=null):TrailPose {
            if(s==null || s.dead || s.riding || editing) return NORMAL
            if(grounded && !s.crouched && !s.hooked) {
                // LEV1 cancels direction immediately on a wall. The remaining
                // cooldown alone must never carry a sliding Hero through it.
                if(field!=null && field.evadeDirection!=0) return when {
                    !animate || field.evadeRest>=46 -> COIL
                    field.evading -> DRIVE
                    else -> SKID
                }
                // Dodging owns the impulse. During ordinary movement keep
                // the stride animation beneath the shield or weapon clip.
                if(moving && animate) return NORMAL
                if(s.guarding in 1..24) return when {
                    !animate -> BRACE
                    s.guarding>12 || (field?.riposte ?: 0)>84 -> DEFLECT
                    else -> BRACE
                }
                // A committed reach, never a predicted hit. Field throws
                // and close strikes share recovery. A hunt needs a real hit.
                if(animate && wild!=null && wild.size==28 && wild[0]==0x574c4431) {
                    if(wild[14]==0 && field!=null && field.recovery>0) {
                        return if(field.recovery>3) LUNGE else COIL
                    }
                    if(wild[14] in 1..4 && wild[11] in 1..10 &&
                        (wild[5] ushr 11 and 4095)>0 && s.castWord==0) {
                        when(wild[5] ushr 6 and 31) {
                            in 21..24 -> return COIL
                            in 12..20 -> return LUNGE
                            in 7..11 -> return COIL
                        }
                    }
                }
            }
            if(grounded) {
                if(!s.crouched) return NORMAL
                if(!animate || !moving) return KNEEL
                return when((tick ushr 3).toInt() and 3) {
                    1 -> PROWL
                    3 -> PLANT
                    else -> KNEEL
                }
            }
            val line=s.cord
            if(!s.hooked || line==null || !Mooring.accepts(line,s.hookX,s.hookY)) return NORMAL
            val remaining=line[3]-line[4]
            return when {
                remaining<=1 -> HANG
                !animate || remaining<=410 -> HAUL
                else -> REACH
            }
        }
    }
}

/** Preserve the five rows through Lowstep. The sixth holds the
 * Tidehand cast, its rods, the Pivot sequences and the Recurve throw.
 * Bake on the existing upload path, never in the frame loop. */
internal object TrailSheet {
    const val MAUL_X=PrismaAtlas.SURVEYOR_WIDTH+1440
    const val WIDTH=MAUL_X+192
    // Append one row without moving a single existing texel.
    const val CLEARING_TOP=PrismaAtlas.SURVEYOR_HEIGHT+364
    const val HEIGHT=CLEARING_TOP+52
    const val U=1f/WIDTH
    const val V=1f/HEIGHT
    // Arcfall ends with two empty cells. Start the next pair of columns
    // on a fresh row so that every old row prefix stays byte identical.
    private fun cell(pose:TrailPose)=if(pose.slot<94)pose.slot else pose.slot+2
    fun left(pose:TrailPose)=when {
        pose.rainruff -> 254+pose.rainStep*36
        pose.sailstep -> 2+pose.sailStep*36
        pose.downstep -> 1862+(pose.slot-340)*36
        pose.sounding -> 1646+pose.soundingStep*36
        pose.crown -> 846+pose.crownStep*36
        pose.zenith -> 2+pose.zenithStep*36
        pose.kestrel -> 1802+pose.liftStep*36
        pose.bellvault -> 1622+pose.vaultStep*36
        pose.windrun -> 1190+pose.windStep*36
        pose.courser -> 1010+pose.chargeStep*36
        pose.bridle -> 434+pose.rideStep*36
        pose.swimming -> 2+pose.swimStep*36
        pose.snare -> 1406+pose.snareStep*36
        pose.highstep -> 1118+pose.highStep*36
        pose.slip -> 722+pose.slipStep*36
        pose.shear -> 434+pose.shearStep*36
        pose.lastwick -> 2+pose.lastStep*36
        // Tallow fills six vacancies on the earlier rows.
        pose.slot in 216..217 -> 1406+(pose.slot-216)*36
        pose.slot in 218..219 -> 1694+(pose.slot-218)*36
        pose.tallow -> 1922
        pose.recurve -> 1634+pose.recurveStep*36
        pose.pivot -> 1202+pose.pivotStep*36
        pose.tidehand -> 2+pose.tideStep*36
        pose.lowstep -> 1474+pose.lowStep*36
        pose.crosscut -> 802+pose.crossStep*36
        pose.silk -> 2+pose.silkStep*36
        pose.lineStep>=9 -> 1814+(pose.lineStep-9)*36
        pose.highline -> 2+pose.lineStep*36
        pose.slot>=116 -> PrismaAtlas.SURVEYOR_WIDTH+2+(pose.slot-116)*36
        else -> PrismaAtlas.SURVEYOR_WIDTH+2+(cell(pose)/6)*72+(pose.slot%2)*36
    }
    fun top(pose:TrailPose)=2+when {
        pose.sailstep || pose.rainruff -> 468
        pose.zenith || pose.crown || pose.sounding || pose.downstep -> 416
        pose.swimming || pose.bridle || pose.courser || pose.windrun || pose.bellvault || pose.kestrel -> 364
        pose.lastwick || pose.shear || pose.slip || pose.highstep || pose.snare -> 312
        pose.slot in 216..219 -> 104
        pose==TrailPose.TALLOW_4 -> 156
        pose.tallow || pose.tidehand || pose.pivot || pose.recurve -> PrismaAtlas.SURVEYOR_HEIGHT+104
        pose.silk || pose.crosscut || pose.lowstep -> PrismaAtlas.SURVEYOR_HEIGHT+52
        pose.slot>=116 -> PrismaAtlas.SURVEYOR_HEIGHT
        else -> (cell(pose)%6/2)*52
    }

    // Final 52 columns. The glove is worn outside the greaves. Four
    // columns of 9×7 crops leave a two-pixel gutter on every side.
    fun palmX(p:TrailPose)=1906+(p.lowStep%4)*13
    fun palmY(p:TrailPose)=210+(p.lowStep/4)*11

    fun bake(pixels:IntArray)=bake(pixels,false)
    private fun bake(pixels:IntArray,rolling:Boolean) {
        require(pixels.size==WIDTH*HEIGHT)
        for(pose in TrailPose.entries) if(pose!=TrailPose.NORMAL) paint(pixels,pose,rolling)
        MaulArt.bake(pixels)
        ShorthaftArt.bake(pixels)
        SilkcutArt.bake(pixels)
        CrosscutArt.bake(pixels)
        TidehandArt.bake(pixels)
        SnareArt.bake(pixels)
        ZenithArt.bake(pixels)
        CrowncutArt.bake(pixels)
    }

    // Keep the original reference cuts intact. Bake the field atlas
    // directly from the same tailored Hero at upload, never between frames.
    fun rgba(pixels:IntArray)=rgba(pixels,false)
    fun fieldRgba(pixels:IntArray)=rgba(pixels,true)
    private fun rgba(pixels:IntArray,rolling:Boolean):ByteArray {
        bake(pixels,rolling)
        val out=ByteArray(pixels.size*4)
        for(i in pixels.indices) {
            val c=pixels[i]
            // The new buffer already holds zero in the unpainted gutters and
            // reserved strips. Preserve RGB even when only alpha is zero.
            if(c==0)continue
            out[i*4]=(c ushr 16).toByte()
            out[i*4+1]=(c ushr 8).toByte()
            out[i*4+2]=c.toByte()
            out[i*4+3]=(c ushr 24).toByte()
        }
        return out
    }

    private fun paint(page:IntArray,p:TrailPose,rolling:Boolean) {
        var base=top(p)*WIDTH+left(p)
        fun original(x:Int,y:Int)=page[(2+y)*WIDTH+2+x]
        // Read all three cloth pigments from the dressed first pose.
        // These hem samples are below the longest sash and outside the cape.
        val coat=original(21,27)
        val shadow=original(16,27)
        val light=original(22,27)
        fun stamp(l:Int,t:Int,art:Array<String>,farBoot:Boolean=false) {
            for(y in art.indices) for(x in art[y].indices) {
                val c=when(art[y][x]) {
                    '.' -> continue
                    '#' -> 0xff211e32.toInt()
                    'd' -> 0xff40354b.toInt()
                    'b' -> 0xff66546b.toInt()
                    'r' -> if(farBoot)0xff875561.toInt() else 0xffab6553.toInt()
                    'g' -> if(farBoot)0xffcc8967.toInt() else 0xffe0ae72.toInt()
                    'w' -> 0xffffefbd.toInt()
                    'm' -> 0xff79bcb8.toInt()
                    's' -> 0xffb8fff0.toInt()
                    'c' -> coat
                    'h' -> shadow
                    'l' -> light
                    else -> error("Unknown thread")
                }
                page[base+(t+y)*WIDTH+l+x]=c
            }
        }
        fun patch(x:Int,y:Int,w:Int,h:Int,l:Int,t:Int) {
            for(row in 0 until h) for(col in 0 until w) {
                val c=original(x+col,y+row)
                if(c!=0) page[base+(t+row)*WIDTH+l+col]=c
            }
        }
        val y=p.chest
        if(p.combat || p.alive || p.bridle || p.working || p.highline || p.lowstep || p.tidehand || p.lastwick || p.shear || p.slip) {
            // Draw through the joints. The scarf, knee and shin move
            // independently. Ground contacts end on the original row 45.
            fun stroke(ax:Int,ay:Int,bx:Int,by:Int,art:Array<String>) {
                val steps=maxOf(kotlin.math.abs(bx-ax),kotlin.math.abs(by-ay),1)
                for(i in 0..steps) {
                    val x=(ax*(steps-i)+bx*i+steps/2)/steps
                    val row=(ay*(steps-i)+by*i+steps/2)/steps
                    stamp(x-art[0].length/2,row-art.size/2,art)
                }
            }
            fun limb(ax:Int,ay:Int,bx:Int,by:Int,strip:String)=stroke(ax,ay,bx,by,arrayOf(strip))
            val arc=p.arc
            if(arc!=null) {
                // Switch the brush across the joint when the forearm
                // levels out. A horizontal cuff still needs full thickness.
                fun sleeve(ax:Int,ay:Int,bx:Int,by:Int) {
                    if(kotlin.math.abs(bx-ax)>=kotlin.math.abs(by-ay))stroke(ax,ay,bx,by,lining)
                    else limb(ax,ay,bx,by,"#hccl#")
                }
                if(p.zenith || p.sounding) {
                    val down=p.sounding
                    val step=if(down)p.soundingStep else p.zenithStep
                    // The raised heel pivots over the same two toe pixels.
                    // The other sole stays planted through all six beats.
                    limb(13,27+y,arc.rearX,arc.rearY,"#hhhch#")
                    limb(arc.rearX,arc.rearY,p.heel,p.heelY-1,"#ddbbd#")
                    stamp(arc.rearX-3,arc.rearY-1,rearKnee)
                    when(p.heelY) {
                        40 -> stamp(7,38,rockToe)
                        42 -> stamp(6,40,rollToe)
                        else -> stamp(p.heel-3,42,boot)
                    }
                    // The lantern swings behind the working shoulder.
                    // Drag the skirt, then fold the knee over its trim.
                    sleeve(12,19+y,7,22+y)
                    sleeve(7,22+y,p.lampX+3,p.lampY-1)
                    stamp(1,23+y,windVent)
                    stamp(6,23+y,skirt)
                    limb(15+p.headX,14+p.headY,16,21+y,"#ddbbdd#")
                    stamp(11+p.headX,14+p.headY,windCollar)
                    patch(8,17,17,4,8+p.headX/2,17+y)
                    patch(8,21,17,3,8,21+y)
                    patch(10,24,14,4,10,24+y)
                    val kneeBent=if(down)step in 3..4 else step==1
                    if(kneeBent)stroke(18,27+y,arc.leadX,arc.leadY,windKnee)
                    else limb(18,27+y,arc.leadX,arc.leadY,"#hhcccl#")
                    limb(arc.leadX,arc.leadY,p.toe,p.toeY-1,"#ddbbd#")
                    stamp(arc.leadX-3,arc.leadY-2,leadKnee)
                    stamp(p.toe-3,42,boot)
                    // Lift the braid as the knees sink. The silk tail hangs
                    // low at full extension before following the rebound.
                    if(down) {
                        // The scarf trails high on impact, distinct from the
                        // lantern arm. The braid catches up as the haft lifts.
                        val roll=if(step in 2..4)arc.scarfY+2 else arc.scarfY-1
                        sleeve(12,18+y,7,roll)
                        sleeve(7,roll,4,arc.scarfY)
                    } else sleeve(12,18+y,4,arc.scarfY)
                    stamp(0,arc.scarfY-2,if(step in 2..3)stepTie else stepTwist)
                    val swing=if(down)when(step){1,5->-1;2,3->2;else->1}
                        else when(step){1,5->2;2,3->-1;else->1}
                    patch(8,3,18,3,8+p.headX-swing,3+p.headY)
                    patch(8,6,18,11,8+p.headX,6+p.headY)
                    patch(8,17,4,3,8+p.headX-swing,17+p.headY-swing)
                    sleeve(19,20+y,arc.elbowX,arc.elbowY)
                    sleeve(arc.elbowX,arc.elbowY,27+p.handX,24+p.handY)
                    stamp(arc.elbowX-3,arc.elbowY-2,stepCuff)
                    stamp(24+p.handX,22+p.handY,gauntlet)
                    stamp(p.lampX,p.lampY-3,wrist)
                    patch(3,29,6,9,p.lampX,p.lampY)
                    return
                }
                if(p.kestrel) {
                    // The trailing heel folds under the cloak. The nearer
                    // thigh then rises past the belt and the toe turns up.
                    limb(13,27+y,arc.rearX,arc.rearY,"#hhcch#")
                    if(p.liftStep==1)stroke(arc.rearX,arc.rearY,p.heel,p.heelY-2,foldedShin)
                    else limb(arc.rearX,arc.rearY,p.heel,p.heelY-2,"#ddbbd#")
                    stamp(arc.rearX-3,arc.rearY-1,rearKnee)
                    stamp(p.heel-3,p.heelY-4,kick)
                    val bend=when(p.liftStep){0->22;1->18;2->15;else->19}
                    // Reverse the pleats as the updraft catches the loose
                    // hem. All three cloth colours belong to this Hero.
                    stamp(0,bend,liftCape)
                    sleeve(12,19+y,6,bend+2)
                    sleeve(6,bend+2,p.lampX+3,p.lampY-2)
                    stamp(6,23+y,skirt)
                    limb(15+p.headX,14+p.headY,16,21+y,"#ddbbdd#")
                    stamp(11+p.headX,14+p.headY,windCollar)
                    patch(8,17,17,7,8,17+y)
                    patch(10,24,14,4,10,24+y)
                    if(p.liftStep==2)stroke(18,27+y,arc.leadX,arc.leadY,windKnee)
                    else limb(18,27+y,arc.leadX,arc.leadY,"#hhcccl#")
                    limb(arc.leadX,arc.leadY,p.toe,p.toeY-2,"#ddbbd#")
                    stamp(arc.leadX-3,arc.leadY-2,leadKnee)
                    stamp(p.toe-3,p.toeY-4,if(p.liftStep==1)kick else raisedToe)
                    // Separate the scarf tip from the returning cloak and
                    // lift the actual fitted braid with the first gust.
                    val curl=arc.scarfY+if(p.liftStep==2)5 else 2
                    sleeve(12,18+y,6,curl)
                    sleeve(6,curl,4,arc.scarfY)
                    stamp(0,arc.scarfY-3,if(p.liftStep in 1..2)liftFork else stepTie)
                    val sway=if(p.liftStep in 1..2)2 else 1
                    patch(8,3,18,3,8+p.headX-sway,3+p.headY)
                    patch(8,6,18,11,8+p.headX,6+p.headY)
                    patch(8,17,4,3,8+p.headX-sway,17+p.headY-sway)
                    // Keep the weapon pivot on the glove through the bank.
                    sleeve(19,20+y,arc.elbowX,arc.elbowY)
                    sleeve(arc.elbowX,arc.elbowY,27+p.handX,24+p.handY)
                    stamp(arc.elbowX-3,arc.elbowY-2,stepCuff)
                    stamp(24+p.handX,22+p.handY,gauntlet)
                    stamp(p.lampX,p.lampY-3,wrist)
                    patch(3,29,6,9,p.lampX,p.lampY)
                    return
                }
                if(p.windrun || p.downstep || p.sailstep) {
                    // Paint the far leg through the coat. Turn the brush
                    // across a folded calf so the hock keeps its volume.
                    fun leg(near:Boolean) {
                        val kx=if(near)arc.leadX else arc.rearX
                        val ky=if(near)arc.leadY else arc.rearY
                        val foot=if(near)p.toe else p.heel
                        val sole=if(near)p.toeY else p.heelY
                        val hip=if(near)18 else 14
                        if(kotlin.math.abs(kx-hip)>kotlin.math.abs(ky-28-y))
                            stroke(hip,28+y,kx,ky,if(near)windKnee else windShadow)
                        else limb(hip,28+y,kx,ky,if(near)"#hhcccl#" else "#hdhhc#")
                        if(kotlin.math.abs(foot-kx)>=kotlin.math.abs(sole-ky))
                            stroke(kx,ky,foot,sole-2,foldedShin)
                        else limb(kx,ky,foot,sole-1,if(near)"#ddbbd#" else "#ddbd#")
                        stamp(kx-3,ky-2,if(near)leadKnee else rearKnee)
                        when {
                            p.sailStep in 2..5 && !near -> stamp(foot-3,sole-4,sweptBoot)
                            p.sailStep in 4..6 && near -> stamp(foot-3,sole-4,flightBoot)
                            p.downstep && near -> stamp(foot-3,sole-4,searchingToe)
                            sole==44 -> stamp(foot-3,sole-2,boot)
                            foot<kx -> stamp(foot-3,sole-4,kick)
                            else -> stamp(foot-3,sole-4,raisedToe)
                        }
                    }
                    leg(false)
                    val swing=when(p) {
                        TrailPose.DOWNSTEP_0 -> 2
                        TrailPose.DOWNSTEP_1 -> 5
                        else -> if(p.sailstep)p.sailStep else p.windStep
                    }
                    // A narrow skirt pleat catches up a beat after push-off.
                    when {
                        p.sailstep -> stamp(1,23+y-(if(swing<4)0 else swing-3),sailHem)
                        p==TrailPose.DOWNSTEP_1 -> stamp(0,18,liftCape)
                        else -> stamp(1,22+y-(if(swing%6 in 0..2)2 else 0),windVent)
                    }
                    sleeve(14,19+y,9,minOf(22+y,p.lampY-3))
                    sleeve(9,minOf(22+y,p.lampY-3),p.lampX+3,p.lampY-1)
                    stamp(6,23+y,skirt)
                    // The high back of the collar tucks under the jaw. Keep
                    // the centre opaque through every shoulder dip.
                    limb(15+p.headX,14+p.headY,17,21+y,"#ddbbdd#")
                    stamp(11+p.headX,14+p.headY,windCollar)
                    // Roll the shoulders forward while leaving the hem
                    // under the armour. The visor stays a single crop.
                    patch(8,17,17,3,10,17+y)
                    patch(8,20,17,4,9,20+y)
                    patch(10,24,14,4,10,24+y)
                    leg(true)
                    // Reverse the ripple as the hips crest the arc. The
                    // heavier lantern passes shoulder height two beats later.
                    val fold=(arc.scarfY+17+y)/2+when {
                        p.sailstep -> if(swing<3)-2 else 1
                        swing%6<3 -> 2
                        else -> -2
                    }
                    sleeve(14,18+y,8,fold)
                    sleeve(8,fold,4,arc.scarfY)
                    if(p.sailstep)stamp(0,arc.scarfY-2,when(swing) {
                        0,1 -> tailCurl
                        2,3 -> tailFork
                        else -> liftFork
                    }) else stamp(0,arc.scarfY-2,when(swing%6) {
                        0,1 -> stepTie
                        2,3 -> stepTwist
                        else -> streamer
                    })
                    sleeve(19,20+y,arc.elbowX,arc.elbowY)
                    sleeve(arc.elbowX,arc.elbowY,27+p.handX,24+p.handY)
                    stamp(arc.elbowX-3,arc.elbowY-2,stepCuff)
                    stamp(24+p.handX,22+p.handY,gauntlet)
                    if(p.downstep || p.sailstep) {
                        val sway=when {
                            p==TrailPose.DOWNSTEP_0 || p.sailStep in 0..1 -> 1
                            p.sailStep in 3..5 -> 3
                            else -> 2
                        }
                        patch(8,3,18,3,8+p.headX-sway,3+p.headY)
                        patch(8,6,18,11,8+p.headX,6+p.headY)
                        patch(8,17,4,3,8+p.headX-sway,17+p.headY-sway)
                    } else patch(8,3,18,14,8+p.headX,3+p.headY)
                    stamp(p.lampX,p.lampY-3,wrist)
                    patch(3,29,6,9,p.lampX,p.lampY)
                    return
                }
                if(p.bridle || p.courser) {
                    // The far boot hooks the belly. The near foot stays on
                    // the same iron while the rider rises in the stirrups.
                    limb(13,27+y,arc.rearX,arc.rearY,"#hhhch#")
                    limb(arc.rearX,arc.rearY,p.heel,p.heelY-1,"#ddbd#")
                    stamp(p.heel-3,p.heelY-4,kick)
                    stamp(arc.rearX-3,arc.rearY-2,rearKnee)
                    stamp(6,22+y,skirt)
                    sleeve(12,19+y,8,p.lampY-4)
                    sleeve(8,p.lampY-4,p.lampX+3,p.lampY-1)
                    limb(16+p.headX,15+p.headY,16,20+y,"#dhccld#")
                    patch(8,17,17,7,8,17+y)
                    patch(10,24,14,4,10,24+y)
                    // A double fold above the knee keeps the coat solid
                    // over the seat even on the high suspension frames.
                    stroke(14,27+y,arc.leadX,arc.leadY,lining)
                    limb(arc.leadX,arc.leadY,p.toe,p.toeY-2,"#ddbbd#")
                    stamp(p.toe-3,p.toeY-4,stirrup)
                    stamp(arc.leadX-3,arc.leadY-2,leadKnee)
                    sleeve(13,18+y,8,(arc.scarfY+17+y)/2)
                    sleeve(8,(arc.scarfY+17+y)/2,4,arc.scarfY)
                    stamp(0,arc.scarfY-2,if(p.rideStep in 0..3)stepTwist else streamer)
                    sleeve(18,20+y,arc.elbowX,arc.elbowY)
                    val gripX=27+arc.handX
                    val gripY=24+arc.handY
                    sleeve(arc.elbowX,arc.elbowY,gripX,gripY)
                    stamp(arc.elbowX-3,arc.elbowY-2,stepCuff)
                    stamp(gripX-3,gripY-2,gauntlet)
                    patch(8,3,18,14,8+p.headX,3+p.headY)
                    patch(8,17,4,3,8+p.headX,17+p.headY)
                    stamp(p.lampX,p.lampY-3,wrist)
                    patch(3,29,6,9,p.lampX,p.lampY)
                    return
                }
                if(p.swimming) {
                    val dive=p.swimStep>=6
                    val armX=27+p.handX
                    val armY=24+p.handY
                    // A shank travels almost horizontally in the tuck.
                    // Turn the brush across the leg and point the boot.
                    fun paddle(kx:Int,ky:Int,foot:Int,sole:Int,near:Boolean) {
                        val folded=kotlin.math.abs(foot-kx)>kotlin.math.abs(sole-ky)
                        if(folded)stroke(kx,ky,foot,sole-1,foldedShin)
                        else limb(kx,ky,foot,sole-1,if(near)"#ddbbd#" else "#ddbd#")
                        stamp(foot-3,sole-4,if(folded)flipper else kick)
                        stamp(kx-3,ky-2,if(near)leadKnee else rearKnee)
                    }
                    limb(13,28+y,arc.rearX,arc.rearY,"#hhchh#")
                    paddle(arc.rearX,arc.rearY,p.heel,p.heelY,false)
                    // Swing the lantern wide of the breastplate. Its arm
                    // lifts first on the dive, then settles as we surface.
                    val lampArm=if(dive)p.lampY+4 else p.lampY-1
                    sleeve(12,20+y,8,lampArm)
                    sleeve(8,lampArm,p.lampX+3,p.lampY-1)
                    val hip=if(dive)21 else 24
                    stamp(if(dive)2 else 4,hip+y,if(dive)buoyant else wetHem)
                    stamp(6,23+y,skirt)
                    limb(16+p.headX,15+p.headY,16,19+y,"#dhccld#")
                    patch(8,17,17,7,8,17+y)
                    patch(10,24,14,4,10,24+y)
                    limb(19,28+y,arc.leadX,arc.leadY,"#hhcccl#")
                    paddle(arc.leadX,arc.leadY,p.toe,p.toeY,true)
                    // The end of the scarf folds over before changing
                    // direction. Keep the loose seam behind the helmet.
                    val fold=(arc.scarfY+18+y)/2+if(dive)-1 else 1
                    sleeve(12,18+y,8,fold)
                    sleeve(8,fold,4,arc.scarfY)
                    stamp(0,arc.scarfY-2,if(dive)streamer else stepTwist)
                    sleeve(19,21+y,arc.elbowX,arc.elbowY)
                    sleeve(arc.elbowX,arc.elbowY,armX,armY)
                    stamp(arc.elbowX-3,arc.elbowY-2,stepCuff)
                    stamp(armX-3,armY-2,when(p.swimStep) {
                        1,2,3 -> scoop
                        7,8,9 -> plunge
                        4,6 -> slideFingers
                        else -> gauntlet
                    })
                    patch(8,3,18,14,8+p.headX,3+p.headY)
                    patch(8,17,4,3,8+p.headX,17+p.headY)
                    stamp(p.lampX,p.lampY-3,wrist)
                    patch(3,29,6,9,p.lampX,p.lampY)
                    return
                }
                if(p.lastwick) {
                    val i=p.lastStep
                    val hx=27+p.handX
                    val hy=24+p.handY
                    // A grounded leg folds underneath the hem. Lay a
                    // horizontal shin with the same weight as a vertical one.
                    fun shin(kx:Int,ky:Int,foot:Int,sole:Int) {
                        if(kotlin.math.abs(foot-kx)>kotlin.math.abs(sole-ky))
                            stroke(kx,ky,foot,sole-1,foldedShin)
                        else limb(kx,ky,foot,sole-1,"#ddbd#")
                        stamp(foot-3,sole-2,if(sole<44)pivot else boot)
                    }
                    val neck=12+p.headX
                    val collar=17+p.headY
                    limb(13,27+y,arc.rearX,arc.rearY,"#hhchh#")
                    shin(arc.rearX,arc.rearY,p.heel,p.heelY)
                    stamp(arc.rearX-3,arc.rearY-1,rearKnee)
                    sleeve(11,20+y,7,21+y)
                    sleeve(7,21+y,p.lampX+3,p.lampY-1)
                    if(i in 3..7)stamp(2,32,fold)
                    else stamp(5,24+y,skirt)
                    patch(8,17,17,7,8,17+y)
                    patch(10,24,14,4,10,24+y)
                    limb(19,28+y,arc.leadX,arc.leadY,"#hhcccl#")
                    shin(arc.leadX,arc.leadY,p.toe,p.toeY)
                    stamp(arc.leadX-3,arc.leadY-2,leadKnee)
                    // The loose end overtakes the shoulder, then pools
                    // beside the wick. Draw the face in front on the fold.
                    val bend=(arc.scarfY+collar)/2-2
                    sleeve(neck,minOf(42,collar),9,bend)
                    sleeve(9,bend,4,arc.scarfY)
                    stamp(0,arc.scarfY-2,ribbon)
                    limb(16,19+y,16+p.headX,minOf(41,collar),"#dhccld#")
                    fun face()=patch(8,3,18,14,8+p.headX,3+p.headY)
                    if(i !in 4..6)face()
                    sleeve(19,21+y,arc.elbowX,arc.elbowY)
                    sleeve(arc.elbowX,arc.elbowY,hx,hy)
                    stamp(arc.elbowX-3,arc.elbowY-2,swordCuff)
                    if(i in 4..6)face()
                    val palm=when(i) {
                        0,1 -> openPalm
                        2,3,4,6,7 -> lowPalm
                        5 -> slackPalm
                        8,9 -> gauntlet
                        else -> knuckle
                    }
                    stamp(hx-3,hy-2,palm)
                    stamp(p.lampX,p.lampY-3,wrist)
                    patch(3,29,6,9,p.lampX,p.lampY)
                    return
                }
                // Field jump. Work around the same sockets as KitArt, even
                // when the tucked ankle passes behind the hip. Switch brush
                // at the knee, not the hip. A folded calf needs its depth.
                val flight=rolling && p.arcfall
                fun jumpLeg(near:Boolean) {
                    val hip=if(near)19 else 13
                    val knee=if(near)arc.leadX else arc.rearX
                    val row=if(near)arc.leadY else arc.rearY
                    val x=if(near)p.toe else p.heel
                    val foot=if(near)p.toeY else p.heelY
                    val top=if(near)29+y else 28+y
                    if(knee-hip>row-top)stroke(hip,top,knee,row,foldedThigh)
                    else limb(hip,top,knee,row,if(near)"#hhcccl#" else "#hhchh#")
                    if(kotlin.math.abs(x-knee)>foot-row-2)
                        stroke(knee,row,x,foot-2,if(near)turnedCalf else foldedShin)
                    else limb(knee,row,x,foot-2,if(near)"#dbbbr#" else "#ddbd#")
                    stamp(x-2,foot-5,if(near)laces else binding,farBoot=!near)
                    val sole=(if(near)catchFoot else trailFoot)[p.slot-84]
                    stamp(x-3,foot+2-sole.size,sole,farBoot=!near)
                    stamp(knee-3,row-2,if(near)catchKnee else bentKnee,farBoot=!near)
                }
                // Keep the rear knee behind the coat. The lifted front
                // boot crosses the hem, then reaches out to catch the fall.
                val twoHands=p.maul || p.shorthaft || p.highline || p.crosscut || p.tidehand || p.snare
                val planted=p.buckler || p.hurt || twoHands || p.spell || p.wading || p.silk || p.crown || p.lowstep || p.pivot || p.recurve || p.shear || p.slip || p.highstep
                if(flight) {
                    jumpLeg(false)
                    // The split tail lifts before contact. The body drops
                    // past it on compression, then the lining settles.
                    val vent=when(p) {
                        TrailPose.AIR_TIP -> 24
                        TrailPose.AIR_FALL -> 22
                        TrailPose.AIR_REACH,TrailPose.LAND_TOUCH -> 20
                        TrailPose.LAND_SINK -> 24
                        else -> 26+y
                    }
                    stamp(1,vent,if(p.slot in 88..92)loftVent else trailVent)
                } else {
                    limb(13,28+y,arc.rearX,arc.rearY,"#hhchh#")
                    if(p.highStep in 0..4 || p.vaultStep==0 || p.vaultStep==3) {
                        // The folded shank is nearly horizontal. Paint its
                        // thickness across the shin and darken the underside.
                        stroke(arc.rearX,arc.rearY,p.heel,p.heelY-1,foldedShin)
                    } else limb(arc.rearX,arc.rearY,p.heel,p.heelY-1,"#ddbd#")
                    stamp(arc.rearX-3,arc.rearY-1,rearKnee)
                    if((p.wading || p.lowstep) && p.heelY<44 && p.heel>p.toe)stamp(p.heel-3,p.heelY-4,raisedToe)
                    else stamp(p.heel-3,p.heelY-2,if(planted && p.heelY<44)pivot else boot)
                }
                // A pleat whips out behind the belt on the two heaviest
                // changes of direction, then folds back under the lamp.
                if(p==TrailPose.PARRY_CONTACT || p==TrailPose.PARRY_SWEEP ||
                    p==TrailPose.HURT_CATCH || p==TrailPose.HURT_RECOIL ||
                    p==TrailPose.MAUL_STRIKE || p==TrailPose.ANVIL_CRUSH || p==TrailPose.SHORT_1 ||
                    p==TrailPose.HIGH_TUCK_0 || p==TrailPose.HIGH_TUCK_1 ||
                    p.crownStep in 1..2 || p.crownStep==6 ||
                    p==TrailPose.SILK_1 || p==TrailPose.SILK_2 || p==TrailPose.SILK_6 ||
                    p==TrailPose.CROSS_1 || p==TrailPose.CROSS_3 ||
                    p==TrailPose.TIDE_3 || p==TrailPose.TIDE_8 ||
                    p.snareStep in 1..2 ||
                    p.pivotStep in 2..4 || p.pivotStep in 9..11 ||
                    p.recurveStep in 1..3 || p==TrailPose.RECURVE_6 ||
                    p==TrailPose.CAST_0 || p==TrailPose.CAST_1 || p==TrailPose.CHANNEL_2)
                    stamp(0,25+y,flyaway)
                // A driving boot pulls the coat lining taut. It catches
                // up with the belt one beat after the lead foot lands.
                if(p.slipStep in 2..6)stamp(0,23+y-(if(p.slipStep in 3..5)3 else 1),slipHem)
                if(p.highStep in 0..5)stamp(1,22+y-(if(p.highStep in 1..3)2 else 0),stepVent)
                if(p.vaultStep in 0..3) {
                    // The pleat rises on impact, then trails the hips as they uncoil.
                    stamp(1,22+y+2*(p.vaultStep-2),windVent)
                }
                if(p.wading) {
                    // The wet hem trails the shoulder. As the boot rises
                    // the lined corner curls up, exposing the dark lining.
                    val lift=(44-minOf(p.heelY,p.toeY))/3
                    stamp(1,26+y-lift,wetHem)
                }
                if(p.lowstep) {
                    val turn=when(p.lowStep) { 1,2,3 -> -3; 0,4,7 -> -1; else -> 1 }
                    stamp(0,23+y+turn,lowHem)
                }
                if(twoHands) {
                    // Free the off hand by hooking the lamp to the belt.
                    limb(11,27+y,p.lampX+3,p.lampY,"#bg#")
                } else {
                    val backArm=if(p.rainruff || p.tallow || p.shear || p.slip || p.highstep)minOf(26+y,p.lampY+3) else if(p.lampY<24) 19+y else 23+y
                    sleeve(12,20+y,7,backArm)
                    sleeve(7,backArm,p.lampX+3,p.lampY-1)
                }
                stamp(6,24+y,skirt)
                if(p.bellvault || p.crown) {
                    limb(15+p.headX,14+p.headY,16,21+y,"#ddbbdd#")
                    stamp(11+p.headX,14+p.headY,windCollar)
                } else limb(16+p.headX,15+p.headY,16,19+y,"#dhccld#")
                patch(8,17,17,7,8,17+y)
                patch(10,24,14,4,10,24+y)
                if(flight)jumpLeg(true) else {
                    limb(19,29+y,arc.leadX,arc.leadY,"#hhcccl#")
                    limb(arc.leadX,arc.leadY,p.toe,p.toeY-1,"#ddbbd#")
                    stamp(arc.leadX-3,arc.leadY-2,leadKnee)
                    if((p.wading || p.lowstep) && p.toeY<44 && p.toe<p.heel)stamp(p.toe-3,p.toeY-2,pivot)
                    else if(planted && p.toeY<44)stamp(p.toe-3,p.toeY-4,raisedToe)
                    else stamp(p.toe-3,p.toeY-2,boot)
                }
                // A loose fold turns over at the apex. The tail is
                // attached at the collar, behind the tailored braid.
                if(flight) {
                    // Lift the fork in the slipstream, show its bright
                    // stitched edge on the turn, then let it fall behind.
                    val fold=(18+y+arc.scarfY)/2-2
                    sleeve(12,18+y,8,fold)
                    sleeve(8,fold,4,arc.scarfY)
                    stamp(0,arc.scarfY-3,when(p.slot) {
                        in 88..92 -> risingFork
                        87 -> flipFork
                        else -> dropFork
                    })
                } else if(p.rainruff) {
                    val fold=(arc.scarfY+18+y)/2-1
                    limb(11,18+y,8,fold,"#hccl#")
                    limb(8,fold,4,arc.scarfY,"#hcl#")
                    stamp(0,arc.scarfY-2,if(p.rainStep in 3..4)stepTwist else wetKnot)
                } else if(p.highStep in 0..5 || p.snare || p.bellvault || p.crown) {
                    // The collar tugs against the loose tail, which turns
                    // over on the climb. Let the stitched edge show briefly.
                    val bend=(arc.scarfY+18+y)/2-1
                    sleeve(12,18+y,8,bend)
                    sleeve(8,bend,5,arc.scarfY)
                    stamp(0,arc.scarfY-2,if(p.highStep in 1..3 || p.snareStep in 1..2 || p.vaultStep in 1..2 || p.crownStep in 1..3)stepTwist else stepTie)
                } else if(p.slipStep in 1..7) {
                    // A forked scarf catches the air. The ribbon's end
                    // still climbs for a tick after the shoulder banks.
                    val kink=(18+y+arc.scarfY)/2
                    sleeve(12,18+y,9,kink)
                    sleeve(9,kink,5,arc.scarfY)
                    stamp(0,arc.scarfY-2,slipTail)
                } else if(p.pivotStep in 0..1) {
                    // On a reversal the free end still points along
                    // the old slipstream. Flip it back over the collar.
                    stamp(12,arc.scarfY-15,turnScarf)
                    stamp(0,13+y,turnFold)
                } else {
                    val fold=(18+y+arc.scarfY)/2-2
                    limb(11,18+y,6,fold,"#hccl#")
                    limb(6,fold,3,arc.scarfY,"#hcl#")
                    stamp(0,arc.scarfY-1,ribbon)
                }
                patch(8,3,18,14,8+p.headX,3+p.headY)
                patch(8,17,4,3,8+p.headX,17+p.headY)
                if(p.slip) {
                    val hx=27+p.handX
                    val hy=24+p.handY
                    sleeve(19,21+y,arc.elbowX,arc.elbowY)
                    sleeve(arc.elbowX,arc.elbowY,hx,hy)
                    stamp(arc.elbowX-3,arc.elbowY-2,swordCuff)
                    stamp(hx-3,hy-2,when(p.slipStep) {
                        in 3..5 -> skidPalm
                        2,6,7 -> slideFingers
                        else -> knuckle
                    })
                    stamp(p.lampX,p.lampY-3,wrist)
                    patch(3,29,6,9,p.lampX,p.lampY)
                    return
                }
                if(p.shear) {
                    val hx=27+p.handX
                    val hy=24+p.handY
                    sleeve(19,21+y,arc.elbowX,arc.elbowY)
                    sleeve(arc.elbowX,arc.elbowY,hx,hy)
                    stamp(arc.elbowX-3,arc.elbowY-2,swordCuff)
                    stamp(p.lampX,p.lampY-3,wrist)
                    stamp(hx-3,hy-3,harvest[p.shearStep])
                    patch(3,29,6,9,p.lampX,p.lampY)
                    // Mint against the normal amber. Only the last cel
                    // catches the light. Retain the fitted cage and wick.
                    if(p.shearStep==7)stamp(p.lampX,p.lampY+4,litPane)
                    return
                }
                if(p.recurve) {
                    val hx=27+p.handX
                    val hy=24+p.handY
                    sleeve(19,21+y,arc.elbowX,arc.elbowY)
                    sleeve(arc.elbowX,arc.elbowY,hx,hy)
                    stamp(arc.elbowX-3,arc.elbowY-2,swordCuff)
                    val glove=when(p.recurveStep) {
                        0 -> releaseTall
                        1 -> releaseFlick
                        2 -> releaseRoll
                        3 -> releaseLow
                        4,5 -> returnPalm
                        else -> returnFist
                    }
                    stamp(hx-3,hy-4,glove)
                    stamp(p.lampX,p.lampY-3,wrist)
                    patch(3,29,6,9,p.lampX,p.lampY)
                    return
                }
                if(p.snare) {
                    // The second hand braces below the chin. Put the
                    // fitted cuffs back above the breastplate and haft.
                    val bend=if(p.snareStep==3)9 else 11
                    sleeve(12,20+y,bend,arc.backY+2)
                    sleeve(19,21+y,arc.elbowX,arc.elbowY)
                    repeat(2) { pass ->
                        if(pass==1)base=SnareArt.foreground(p)
                        sleeve(bend,arc.backY+2,arc.backX,arc.backY)
                        sleeve(arc.elbowX,arc.elbowY,27+p.handX,24+p.handY)
                        stamp(arc.elbowX-3,arc.elbowY-2,stepCuff)
                        stamp(arc.backX-3,arc.backY-2,gauntlet)
                        stamp(24+p.handX,22+p.handY,knuckle)
                        patch(3,29,6,9,p.lampX,p.lampY)
                    }
                    return
                }
                if(p.tidehand) {
                    val bend=minOf(32,arc.backY+2)
                    sleeve(12,20+y,14,bend)
                    sleeve(19,21+y,arc.elbowX,arc.elbowY)
                    patch(3,29,6,9,p.lampX,p.lampY)
                    // The reel, cuffs and both grips stay in front of
                    // the breastplate. Only the belt holds the lamp.
                    repeat(2) { pass ->
                        if(pass==1)base=TidehandArt.foreground(p)
                        sleeve(14,bend,arc.backX,arc.backY)
                        sleeve(arc.elbowX,arc.elbowY,27+p.handX,24+p.handY)
                        stamp(arc.elbowX-3,arc.elbowY-2,swordCuff)
                        stamp(arc.backX-3,arc.backY-2,gauntlet)
                        stamp(24+p.handX,22+p.handY,knuckle)
                    }
                    return
                }
                if(p.lowstep) {
                    val hx=27+p.handX
                    val hy=24+p.handY
                    sleeve(18,21+y,arc.elbowX,arc.elbowY)
                    sleeve(arc.elbowX,arc.elbowY,hx,hy)
                    stamp(arc.elbowX-3,arc.elbowY-2,swordCuff)
                    stamp(p.lampX,p.lampY-3,wrist)
                    patch(3,29,6,9,p.lampX,p.lampY)
                    // Lay out the pressing fingers, then curl them under
                    // the forearm during the step back through center.
                    repeat(2) { pass ->
                        if(pass==1)base=(palmY(p)+4-hy)*WIDTH+palmX(p)+4-hx
                        if(hy>=40) {
                            val dx=(arc.elbowX-hx).coerceIn(-2,2)
                            limb(hx+dx,hy-4,hx,hy-1,"#hcm#")
                            stamp(hx-3,hy-2,lowPalm)
                        } else stamp(hx-3,hy-2,if(p.lowStep in 3..5)gauntlet else knuckle)
                    }
                    return
                }
                if(p.crosscut) {
                    val switch=p.crossStep in 3..4
                    val ex=when(p.crossStep) { 2 -> 6; 3 -> 21; 4 -> 24; else -> 8 }
                    val ey=when(p.crossStep) { 1,2 -> 22; 3 -> 25; 4 -> 23; else -> 27 }
                    // Lay the same fitted sleeves and cuffs over armor.
                    // Only the unarmed body receives the upper arms.
                    sleeve(if(switch)12 else 19,21+y,arc.elbowX,arc.elbowY)
                    sleeve(if(switch)19 else 12,20+y,ex,ey)
                    repeat(2) { pass ->
                        if(pass==1)base=CrosscutArt.foreground(p)
                        sleeve(ex,ey,arc.backX,arc.backY)
                        sleeve(arc.elbowX,arc.elbowY,27+p.handX,24+p.handY)
                        stamp(ex-2,ey-1,roseKnot)
                        stamp(arc.elbowX-3,arc.elbowY-2,swordCuff)
                        stamp(arc.backX-3,arc.backY-2,gauntlet)
                        stamp(24+p.handX,22+p.handY,knuckle)
                        patch(3,29,6,9,p.lampX,p.lampY)
                    }
                    return
                }
                if(p.highline) {
                    val hx=27+p.handX
                    val hy=24+p.handY
                    val reverse=p.lineStep in 2..3
                    // Cross the lower arm below the chin on the return
                    // stroke. The high cuff always remains outside the face.
                    val shoulder=if(reverse)15 else 20
                    sleeve(if(reverse)20 else 12,20+y,17,23+y)
                    sleeve(17,23+y,arc.backX,arc.backY)
                    sleeve(shoulder,20+y,arc.elbowX,arc.elbowY)
                    sleeve(arc.elbowX,arc.elbowY,hx,hy)
                    // The moving line above this glove belongs to Mooring.
                    // Only the short tail through the ratchet lives here.
                    limb(hx,hy,arc.backX,arc.backY,"#wg#")
                    limb(arc.backX,arc.backY,24,25+y,"#rg#")
                    if(p.lineStep in 8..9)stamp(24,24+y,bight)
                    stamp(21,23+y,ratchet)
                    stamp(arc.backX-3,arc.backY-2,if(reverse)knuckle else gauntlet)
                    stamp(hx-3,hy-3,if(reverse)farRing else nearRing)
                    patch(3,29,6,9,p.lampX,p.lampY)
                    return
                }
                if(twoHands) {
                    // Fold the far elbow around the second grip. The Reed
                    // uses a wider stance between the gloves than the maul.
                    val bend=maxOf(24+y,arc.backY+2)
                    val arm=if(p.shorthaft)9 else 13
                    sleeve(12,20+y,arm,bend)
                    sleeve(arm,bend,arc.backX,arc.backY)
                }
                sleeve(19,21+y,arc.elbowX,arc.elbowY)
                sleeve(arc.elbowX,arc.elbowY,27+p.handX,24+p.handY)
                if(flight)stamp(arc.elbowX-3,arc.elbowY-2,flightCuff)
                if(p.highstep)stamp(arc.elbowX-3,arc.elbowY-2,stepCuff)
                if(p.bellvault)stamp(arc.elbowX-3,arc.elbowY-2,vaultBrace)
                if(p.silk || p.crown) {
                    // A folded silk edge at the sword elbow. Keep the
                    // gloved knuckles open to the light above the cup.
                    stamp(arc.elbowX-3,arc.elbowY-2,swordCuff)
                }
                if(twoHands)stamp(arc.backX-3,arc.backY-2,gauntlet)
                if(flight) {
                    // Open the fingers on the descent. Leave the centre
                    // of the glove under the bow and weapon pivot.
                    val grip=when(p.slot) {
                        in 87..90 -> balancingHand
                        91,92 -> bracedHand
                        else -> knuckle
                    }
                    stamp(24+p.handX,22+p.handY,grip)
                } else when(p.spellStep) {
                    0,1 -> stamp(25+p.handX,20+p.handY,castPalm)
                    2,3 -> stamp(25+p.handX,21+p.handY,castCurl)
                    4 -> stamp(25+p.handX,22+p.handY,openPalm)
                    else -> stamp((if(p.silk || p.crown || p.pivot || p.tallow || p.rainruff || p.highstep)24 else 25)+p.handX,22+p.handY,knuckle)
                }
                // One drop under the brim, then two on separate arcs. Leave
                // the tailored face and the rear lantern pixels unobscured.
                when(p.rainStep) {
                    1 -> stamp(28,12,bead)
                    2 -> stamp(29,15,bead)
                    3 -> { stamp(24,5,spray); stamp(26,17,bead) }
                    4 -> { stamp(26,2,spray); stamp(29,18,bead) }
                    5 -> stamp(29,6,bead)
                }
                if(!twoHands)stamp(p.lampX,p.lampY-3,wrist)
                patch(3,29,6,9,p.lampX,p.lampY)
                return
            }
            if(p.alive) {
                // Articulate the hips, knees, cuffs and ankles individually.
                // The rising knee folds toward the leading hand while the
                // weight-bearing shin stays nearly vertical at mid-stance.
                val fast=p.slot in 30..41
                val sail=p.airborne
                val dive=p.slot>=46
                val lean=p.strideLean
                fun leg(near:Boolean) {
                    val foot=if(near)p.toe else p.heel
                    val sole=if(near)p.toeY else p.heelY
                    val hip=p.strideHip(near)
                    val knee=p.strideKneeX(near)
                    val row=p.strideKneeY(near)
                    limb(hip,28+y,knee,row,if(near)"#hhcccl#" else "#hhchh#")
                    // Keep a folded calf full through a shallow backswing.
                    // A horizontal strip here would thin to one pixel.
                    if(rolling && p.gait && sole<44 && kotlin.math.abs(foot-knee)>sole-row)
                        stroke(knee,row,foot,sole-2,foldedShin)
                    else limb(knee,row,foot,sole-1,if(near)"#ddbbd#" else "#ddbd#")
                    stamp(knee-3,row-2,if(near)leadKnee else rearKnee)
                    if(rolling && p.gait) {
                        // The far ankle reaches the same phase half a cycle
                        // later. Draw into the shin, before the nearer leg,
                        // leaving the original lamp, cuffs and knee sockets.
                        val beat=(p.slot-18+if(near)0 else 6)%12
                        val cut=(if(fast)runSoles else walkSoles)[beat]
                        stamp(foot-3,sole+2-cut.size,cut,farBoot=!near)
                    } else stamp(foot-3,sole-2,boot)
                }
                leg(false)
                leg(true)
                // Tapered cloth streams out behind the shoulder. Braid and
                // face pigments are copied from the already tailored Hero.
                val tail=when {
                    dive -> 11
                    sail -> 16+(p.slot and 3)
                    fast -> 19+(p.slot%4)
                    p.gait -> 22+(p.slot%3)
                    else -> 26+(p.slot and 1)
                }
                val elbow=(p.lampX+6).coerceAtMost(10)
                limb(12,20+y,elbow,p.lampY-5,"#hccl#")
                limb(elbow,p.lampY-5,p.lampX+3,p.lampY-1,"#hclm#")
                stamp(6+lean,24+y,skirt)
                // Preserve the collar, breastplate, coat and sash.
                patch(8,17,17,7,8,17+y)
                patch(10,24,14,4,10,24+y)
                limb(10,18+y,3,tail,"#hcl#")
                stamp(0,tail-1,ribbon)
                patch(8,3,18,14,8+p.headX,3+p.headY)
                patch(8,17,4,3,8+p.headX,17+p.headY)
                val elbowX=(if(sail)24 else if(fast)23 else 22)+p.handX/2
                val elbowY=if(dive)19 else if(sail)20 else 25+y
                limb(20,21+y,elbowX,elbowY,"#hccl#")
                limb(elbowX,elbowY,27+p.handX,24+p.handY,"#hclm#")
                stamp(25+p.handX,22+p.handY,knuckle)
                stamp(p.lampX,p.lampY-3,wrist)
                patch(3,29,6,9,p.lampX,p.lampY)
                return
            }
            // Only the field dodge uses these two cells. COIL is also
            // the resting counter pose, so leave its silhouette alone.
            if(p==TrailPose.DRIVE || p==TrailPose.SKID) {
                val tuck=p==TrailPose.DRIVE
                val rear=if(tuck)12 else 13
                val lead=if(tuck)26 else 19
                val kneeY=if(tuck)40 else 38
                val offElbow=if(tuck)27 else 26
                limb(13,28+y,rear,kneeY,"#hhchh#")
                limb(rear,kneeY,p.heel,p.heelY-1,"#ddbd#")
                stamp(rear-3,kneeY-1,rearKnee)
                stamp(p.heel-3,p.heelY-2,boot)
                // Fold the front shin underneath on the impulse. Shoot
                // the sole out ahead of the hips as it takes the weight.
                limb(lead,35,p.toe,43,"#ddbbd#")
                stamp(p.toe-3,p.toeY-2,boot)
                limb(12,19+y,7,offElbow,"#hccl#")
                limb(7,offElbow,p.lampX+3,p.lampY-1,"#hclm#")
                stamp(p.lampX,p.lampY-3,wrist)
                patch(3,29,6,9,p.lampX,p.lampY)
                stamp(6,24+y,skirt)
                patch(8,17,17,7,8,17+y)
                patch(10,24,14,4,10,24+y)
                limb(18,29+y,lead,35,"#hhcccl#")
                stamp(lead-3,34,leadKnee)
                // A forked scarf flies flat above the flung-back lamp,
                // then folds down onto the shoulder during the brake.
                stamp(0,if(tuck)16 else 19,if(tuck)slipstream else fallingScarf)
                patch(8,3,18,14,8+p.headX,3+p.headY)
                patch(8,17,4,3,8+p.headX,17+p.headY)
                val hand=27+p.handX
                val grip=24+p.handY
                val elbow=if(tuck)21 else 19
                val armY=if(tuck)32 else 28
                limb(18,21+y,elbow,armY,"#hccl#")
                limb(elbow,armY,hand,grip,"#hclm#")
                stamp(hand-2,grip-2,knuckle)
                return
            }
            val knee=when(p) {
                TrailPose.COIL -> 8
                TrailPose.FLECHE -> 7
                TrailPose.EXTEND -> 8
                TrailPose.SET_POINT,TrailPose.POISE -> 13
                TrailPose.DEFLECT -> 11
                TrailPose.BRACE -> 9
                else -> 10
            }
            val lead=when(p) {
                TrailPose.BITE_TOOL,TrailPose.LOW_TOOL,TrailPose.SET_LOW -> 26
                TrailPose.FLECHE -> 27
                TrailPose.EXTEND -> 26
                TrailPose.POISE,TrailPose.SET_POINT -> 21
                TrailPose.COIL -> 25
                TrailPose.BRACE -> 21
                else -> 24
            }
            val kneeY=36+y/2
            limb(14,28+y,knee,kneeY,"#hhchh#")
            limb(knee,kneeY,p.heel,p.heelY-1,"#ddbd#")
            stamp(knee-3,kneeY-1,rearKnee)
            limb(19,28+y,lead,kneeY-1,"#hhcccl#")
            limb(lead,kneeY,p.toe,43,"#ddbbd#")
            stamp(lead-3,kneeY-2,leadKnee)
            val loaded=rolling && p.toolStep>=0
            if(loaded) {
                // Flex inside the standing boot. Its welt stays put while
                // the weight rolls forward and the rear heel peels up.
                stamp(p.heel-3,p.heelY-11,workGaiter,true)
                stamp(p.toe-3,p.toeY-11,workGaiter)
                val rear=when(p.toolStep) {
                    0,1 -> flatSole
                    3 -> pushOff
                    else -> rollingHeel
                }
                stamp(p.heel-3,p.heelY+2-rear.size,rear,true)
                stamp(20,p.toeY-2,workSole)
            } else {
                stamp(p.heel-3,p.heelY-2,boot)
                stamp(p.toe-3,p.toeY-2,boot)
            }
            // The off arm swings the same caged lamp. The leading cuff
            // meets the equipped grip, even in the low travelling pose.
            if(p.archery) {
                // A high shot lifts the chin away from the collar. Tuck
                // the scarf behind the jaw and down into the breastplate.
                limb(16+p.headX,15+p.headY,16,19+y,"#dhccld#")
                // Both hands on the bow. Clip the lantern to the belt.
                limb(10,26+y,p.lampX+3,p.lampY,"#bd#")
            } else {
                limb(12,20+y,p.lampX+3,p.lampY-1,"#hccl#")
                stamp(p.lampX,p.lampY-3,wrist)
            }
            stamp(6,25+y,skirt)
            patch(8,17,17,7,8,17+y)
            patch(10,24,14,4,10,24+y)
            patch(8,3,18,14,8+p.headX,3+p.headY)
            patch(8,17,4,3,8+p.headX,17+p.headY)
            if(p.archery) {
                val hand=27+p.handX
                val joint=24+p.handY
                val draw=when(p.recoil) { 0->15;1->11;2->9;3->10;4->13;else->16 }
                val elbow=(draw-6).coerceAtLeast(3)
                val grip=19-p.tilt*2+p.recoil
                limb(12,20+y,elbow,grip+2,"#hccl#")
                limb(elbow,grip+2,draw,grip,"#hclm#")
                stamp(draw-2,grip-2,if(p.recoil in 1..3)openPalm else knuckle)
                limb(20,20+y,23,22+p.tilt*3+y,"#hccl#")
                limb(23,22+p.tilt*3+y,hand,joint,"#hclm#")
                stamp(hand-2,joint-2,knuckle)
                patch(3,29,6,9,p.lampX,p.lampY)
                return
            }
            if(p.working) {
                val hand=27+p.handX
                val joint=24+p.handY
                val high=joint<20
                val elbow=if(high)23 else 20+p.headX/2
                val mid=if(high)joint+7 else 25+y
                if(loaded) {
                    // Let the belt end lag the downswing and fold in at
                    // recovery. Keep the far wrist and lamp in front.
                    when(p.toolStep) {
                        2,3 -> stamp(6,28+y,workStream)
                        4,5 -> stamp(9,28+y,workFold)
                        else -> stamp(7,28+y,workSweep)
                    }
                    // Bunch the sleeve under the raised haft, then lead
                    // with the elbow. A one-row brush goes flat at contact.
                    val ex=when(p.toolStep) { 0,5->17;1->21;2->22;else->24 }
                    val ey=when(p.toolStep) { 1->21;2->24;else->26+y }
                    val cuff=maxOf(joint,19+p.headY)
                    stroke(19,20+y,ex,ey,workEdge)
                    stroke(ex,ey,hand,cuff,workEdge)
                    stroke(19,20+y,ex,ey,workSleeve)
                    stroke(ex,ey,hand,cuff,workSleeve)
                    if(high)limb(elbow,mid,hand,joint,"#hclm#")
                    stamp(ex-2,ey-2,workSeam)
                } else {
                    limb(19,20+y,elbow,mid,"#hccl#")
                    limb(elbow,mid,hand,joint,"#hclm#")
                }
                stamp(hand-2,joint-2,if(p.toolStep<0)openPalm else knuckle)
                patch(3,29,6,9,p.lampX,p.lampY)
                return
            }
            val elbow=if(p.guard) 21 else if(p.spear) 25+p.handX else if(p==TrailPose.LUNGE) 25 else 23
            val bend=if(p.spear) -y else if(p.guard) 3 else if(p==TrailPose.LUNGE) 0 else 2
            limb(21,21+y,elbow,23+y+bend,"#hccl#")
            limb(elbow,23+y+bend,27+p.handX,24+p.handY,"#hclm#")
            stamp(25+p.handX,22+p.handY,knuckle)
            patch(3,29,6,9,p.lampX,p.lampY)
            return
        }
        if(p.low) {
            stamp(3,19+y,fold)
            stamp(p.heel-4,p.heelY-7,kneecap)
            stamp(p.toe-6,p.toeY-10,stride)
        } else {
            stamp(6,22+y,flare)
            stamp(p.heel-3,p.heelY-11,calf)
            stamp(p.toe-6,p.toeY-8,bent)
        }
        stamp(p.heel-3,p.heelY-2,boot)
        stamp(p.toe-3,p.toeY-2,boot)
        // Use exactly the Hero's build, collar and outerwear, including
        // the braid clasp at the shoulder and the lantern's cage and wick.
        patch(8,17,16,7,8,17+y)
        patch(10,24,13,4,10,24+y)
        patch(8,3,18,14,8+p.headX,3+p.headY)
        patch(8,17,4,3,8+p.headX,17+p.headY)
        if(p.low) {
            stamp(p.lampX+2,p.lampY-6,sleeve)
            stamp(21,21+y,fist)
        } else {
            stamp(4,19+y,harness)
            stamp(13,21+y,ratchet)
            when(p) {
                TrailPose.REACH -> stamp(19,4,reach)
                TrailPose.HAUL -> stamp(18,14,haul)
                else -> stamp(19,11,hang)
            }
        }
        patch(3,29,6,9,p.lampX,p.lampY)
    }
    // The coat folds over the low thigh. One knee takes the weight
    // and the forward boot plants a separate, raised shin.
    private val fold=arrayOf(
        "........##########",
        "......##hccccclllc##",
        "....##hhhccclcccccch#",
        "...#hlhhhhcccccccchh#",
        "...#clchhhcccccccchh#",
        "..#hclchhhccccccchhh#",
        "..#cclcchhhhccccchhh#",
        ".#hclccchhhhccchhhhh#",
        ".#hccc######ggg#######",
        "#hcch##gggggwwwgggg#h#",
        "#lll##hhccchggghhhccch#",
        "#cc##hhhccllllcchhhhh#",
        "###.##hhhhhhcccc####",
        ".....###########"
    )
    // Fingers part under the cap, pinch, roll the stem into the palm,
    // then guide the two pale gills edge-first through the cage.
    private val harvest=arrayOf(
        arrayOf("...#w#.","..#gg#.",".#mgg#w","#mgrgg#","#hgrr#.",".#hh#..","..##..."),
        arrayOf(".#w.#w.",".#g.#g#",".#g#g#.","#mggrg#","#mgrgg#",".#rrr#.","..###.."),
        arrayOf("..#gg#.",".#g##gw","#mgswg#","#mgggr#",".#rgg#.","..#mm#.","..#hd#."),
        arrayOf("..#ss#.","..#mms#",".#gwwg#","#mgrgg#","#mgggr#",".#rrr#.","..###.."),
        arrayOf("..sss..",".smwwm.","..#mw#g",".#sggg#","#mgrr#.",".#mm#..","..##..."),
        arrayOf(".ss....","smwms..",".#wsgg#","#ggmrg#","#rrrmm#",".###hh#","....##."),
        arrayOf("...##..","..#mg#.",".#ggg##","#sggrmg",".ms#rr#","..w.##.","......."),
        arrayOf("...###.",".##grr#","#wgggm#",".#rggm#","..#rr#.","...##..",".......")
    )
    private val litPane=arrayOf(".mssm.",".mswm.",".mssm.")
    // Water pulls the toe into line with the calf, then the sole
    // turns broadside to drive the next stroke.
    private val stirrup=arrayOf(
        "#bdddg#..",
        "#ddbrgg#.",
        "#ddbbbbd#",
        "#ddddddd#",
        ".#ggggg#.",
        "..#####.."
    )
    private val rockToe=arrayOf(
        ".#ddbd#",
        "#rbgbd#",
        "#rgbbd#",
        ".#ggbb#",
        "..#rgbd#",
        "...#rgb#",
        "....#gg#",
        ".....###"
    )
    private val rollToe=arrayOf(
        ".#ddbd#",
        "#bbbbbd#",
        "#rggbbdd#",
        ".##rrggg#",
        "...##rgg#",
        "......###"
    )
    private val kick=arrayOf(
        ".#ddbd#.",
        ".#bggb#.",
        ".#dbbbd#",
        ".#rgggb#",
        "..#rdgg#",
        "...#####"
    )
    private val flipper=arrayOf(
        ".###....",
        "#bdg##..",
        "#dbggb#.",
        "#rbbbbd#",
        ".#grgg#.",
        "..####.."
    )
    private val buoyant=arrayOf(
        "####..........",
        "#llc#...###...",
        ".#lcc###lcl##.",
        ".#hcclllllccl#",
        "#hlhcccccccch#",
        "###hhhccchhh#.",
        "...#########.."
    )
    private val streamer=arrayOf(
        "..#lg###",
        ".#cc#ll#",
        "#lcchc#.",
        ".#lcch#.",
        "..#clch#",
        "...##hc#",
        ".....###"
    )
    private val scoop=arrayOf(
        "..gw#g.",
        ".#gggw#",
        ".#rggg#",
        "#msrg#.",
        ".#mm#.."
    )
    private val plunge=arrayOf(
        ".#mm#..",
        "#msgr#.",
        "#rgggg#",
        ".#grgw#",
        "..gw#g."
    )
    private val liftCape=arrayOf(
        ".###",
        "#llc##....####",
        "#hllcc####cllc#",
        ".#hcllccclllch#",
        "..#hccclllcchh#",
        "...#hhccchhhg#",
        "....#hhdhhgg#",
        "...#cllcgggr#",
        "..#cllccrdd#",
        ".#hhchhh###",
        ".#hh###",
        "..##"
    )
    private val liftFork=arrayOf(
        ".##....#",
        "#lc#..#g#",
        "#lc###lg#",
        ".#lclcc#",
        ".#hclch#",
        "..#hcc#",
        "...###"
    )
    private val windCollar=arrayOf(
        ".#######..",
        "#ddbbddd#.",
        "#hccclldd#",
        "#hccllggg#",
        "##lddggr##",
        ".######..."
    )
    private val windKnee=arrayOf("#","l","c","c","h","h","#")
    private val windShadow=arrayOf("#","c","h","h","d","#")
    private val windVent=arrayOf(
        "...####.....##",
        ".##llcg#####lc#",
        "#hhccclllccch#",
        ".##hhccchhhc##",
        "...##hhddggdh#",
        "....#llc##hd#",
        "..##gg##..##",
        ".#####"
    )
    private val foldedShin=arrayOf("#","d","b","d","#")
    private val sweptBoot=arrayOf(
        "..######.",
        ".#rbgggr#",
        "#grbbdbd#",
        "#ggbddd#.",
        ".#rbbd#..",
        "..####..."
    )
    private val flightBoot=arrayOf(
        ".#dbbd##.",
        "#dbggr#r#",
        "#rdbbbgr#",
        ".#rgbbg#.",
        "..#rgg#..",
        "...###..."
    )
    private val sailHem=arrayOf(
        "...........#####",
        "##...######lclc#",
        "#l###lllcclccch#",
        ".#llccchhhhhhd#",
        "..#cchhhggggr#",
        "...##gggrdd##",
        "..#grdd####",
        "..#####"
    )
    private val tailCurl=arrayOf(
        "...#####",
        ".##llcl#",
        "#mlccch#",
        "#gchhh#.",
        ".#ch##..",
        "..#g#..."
    )
    private val tailFork=arrayOf(
        ".###....",
        "#lcc####",
        ".#glcccl",
        "##cchhhh",
        "#lg#####",
        ".##....."
    )
    private val slackPalm=arrayOf(
        ".......",
        ".####..",
        "#mggr##",
        "#rrggg#",
        ".######"
    )
    private val lining=arrayOf("#","l","c","h","#")
    private val nearRing=arrayOf(
        "..###..",
        ".#gww#.",
        "#rg#gg#",
        "#bbsmr#",
        "#bgwgr#",
        ".#rrr#.",
        "..###.."
    )
    private val farRing=arrayOf(
        "..###..",
        ".#wwg#.",
        "#gg#gr#",
        "#rmsbb#",
        "#rgwg#.",
        ".#rr#..",
        "..##..."
    )
    private val bight=arrayOf(
        "..####.",
        ".#wggg#",
        ".#g##g#",
        ".#g##r#",
        ".#g##r#",
        ".#grrr#",
        "..####."
    )
    private val turnScarf=arrayOf(
        "................###",
        "..............##mlc#",
        ".............#mlch#",
        ".............#lch#",
        ".............#lch##",
        ".............#lcccl#",
        "............#lch##g#",
        "............#lch#.##",
        "...........#lcch#",
        "..........#lcchh#",
        ".........#lccch#",
        "........#lcchh#",
        "......##lcchh#",
        "....##llcchh#",
        ".###llccchh#",
        "#lccchhhh##",
        ".########"
    )
    private val turnFold=arrayOf(
        "..#####",
        ".#mlcll##",
        "#lch##clc##",
        "#ch#..#hcll##",
        "#hcl####hcclc#",
        ".#lllccccchh#",
        "..##chhh###",
        "....####"
    )
    private val ribbon=arrayOf(
        "..###",
        "#llcc#",
        ".#ccch#",
        "##.###"
    )
    private val slipstream=arrayOf(
        ".####....####",
        "#lllc####llcc#",
        ".#cclllllcchcc#",
        "..##chcccchhclc#",
        ".#lcc######hclc#",
        "#cc##.....#hcclc#",
        "###........#hcclc#",
        "............#hcclc#",
        ".............#hcccl#",
        "..............####"
    )
    private val fallingScarf=arrayOf(
        "......#####",
        "....##llclc#",
        "...#lccccclc#",
        "...#cch###hc#",
        "..#clh#...##",
        "##cchc#",
        "#cch#lc#",
        "###..##"
    )
    private val rearKnee=arrayOf(
        ".#ddbd#",
        "#dgrrd#",
        ".#dbd#"
    )
    private val leadKnee=arrayOf(
        ".#####",
        "#bmmsg#",
        "#dgggr#",
        ".#dbd#"
    )
    private val openPalm=arrayOf(
        "....#g#",
        "..##gw#",
        ".#mggg#",
        "#mrggg#",
        ".####."
    )
    // Each crop shares a socket at (3,4). The bright seam follows
    // the fingertips through pronation, then wraps over the fist.
    private val releaseTall=arrayOf(
        "...#w#.",
        ".#w#g#w",
        ".#g#g#g",
        "#ggggg#",
        "#rgggr#",
        ".#rrr#.",
        ".#msm#.",
        ".#ddd#."
    )
    private val releaseFlick=arrayOf(
        ".....#w",
        "...##gg",
        ".#wgg##",
        ".#ggggw",
        "#mgggr#",
        "#msrr#.",
        ".#md#..",
        "..##..."
    )
    private val releaseRoll=arrayOf(
        ".......",
        "...##..",
        ".##gw##",
        "#mggggw",
        "#srgr##",
        "#mrgggw",
        ".##rr##",
        "...##.."
    )
    private val releaseLow=arrayOf(
        "..##...",
        ".#mm#..",
        "#msrg#.",
        ".#rggw#",
        ".#rgg#.",
        "..#g#g#",
        "..#g#w#",
        "...#w#."
    )
    private val returnPalm=arrayOf(
        "..#w#..",
        "..#g#w#",
        "#w#gg#w",
        "#ggrgg#",
        ".#rggrw",
        ".#ggr##",
        ".#msm#.",
        "..###.."
    )
    private val returnFist=arrayOf(
        "..###..",
        ".#wgw##",
        "#ggggg#",
        "#r#wwr#",
        "#rrgg#.",
        ".#rrr#.",
        ".#msm#.",
        ".#ddd#."
    )
    private val castPalm=arrayOf(
        "...#w#",
        "...#g##",
        ".##gggw",
        "#msmg#.",
        "#mgggg#",
        ".#rr#g#",
        "..###.#"
    )
    private val castCurl=arrayOf(
        "..#w##.",
        "..#ggw#",
        ".#msgg#",
        "#mgg##.",
        ".#rrg#.",
        "..###.."
    )
    private val stepVent=arrayOf(
        ".....#######",
        "...##lllcclc#",
        ".##lccchhhhc#",
        "#lcchhh#####",
        ".##cc##ggg#",
        "#chh#gr###",
        "#######"
    )
    private val bead=arrayOf("m.","sm",".m")
    private val spray=arrayOf("..ms","mm..")
    private val wetKnot=arrayOf(
        "....##..",
        "..##clh#",
        ".#hccl#.",
        "#hccl#..",
        "#hlg#...",
        ".#g#....",
        ".m#....."
    )
    private val stepTie=arrayOf(
        "...###..",
        ".##llc#.",
        "#mlccch#",
        ".#cchh#.",
        "##hh##..",
        "#lg#....",
        ".##....."
    )
    private val stepTwist=arrayOf(
        ".####...",
        "#llcc##.",
        ".#hccll#",
        "###hcc#.",
        "#lg##h#.",
        ".##..#.."
    )
    private val vaultBrace=arrayOf(
        ".#####.",
        "#lcgms#",
        "#hcgrm#",
        "#hdrg#.",
        ".####.."
    )
    private val stepCuff=arrayOf(
        "..###..",
        ".#lcml#",
        "#hcclg#",
        ".#hcgr#",
        "..###.."
    )
    private val slipHem=arrayOf(
        "###.....######",
        ".#ll####llllcc#",
        "..#clllllccccch#",
        ".#hhccccchhhhhh#",
        "#lccchhhh######",
        "#####ggg##"
    )
    private val slipTail=arrayOf(
        "##.####",
        "#l#llcl#",
        ".#lcclc#",
        "##chhh#",
        "#cc###",
        ".##"
    )
    private val slideFingers=arrayOf(
        "..####.",
        ".#mggw#",
        "#msrrg#",
        ".#gg#gw",
        "..#g#w."
    )
    private val skidPalm=arrayOf(
        ".#mm#..",
        "#msgr#.",
        "#mgrgg#",
        ".#rgggw",
        "..gw#w."
    )
    private val lowPalm=arrayOf(
        ".#mg##.",
        ".#smgg#",
        "#mgrgg#",
        "#grgwgg",
        "##r#r#r"
    )
    private val lowHem=arrayOf(
        "##.......#####",
        "#l###..##hhcch#",
        ".#lll##hccchhh#",
        "..#cclllchhh##",
        "##hchhhccc##",
        "#llhc####g#",
        ".###.....#"
    )
    private val roseKnot=arrayOf(
        ".#gw#",
        "#grgr#",
        ".#rr#",
        "..##."
    )
    private val swordCuff=arrayOf(
        ".#lsm#.",
        "#lccmg#",
        "#hccgr#",
        ".#hgr#.",
        "..###.."
    )
    private val knuckle=arrayOf(
        ".#####",
        "#mgwwg#",
        "#mgggr#",
        ".#rrr#",
        "..###"
    )
    private val gauntlet=arrayOf(
        ".####.",
        "#rbgg#",
        "#mggg#",
        "#mrrg#",
        ".####."
    )
    // The pressure point moves from 22 to 24 inside a fixed eight-pixel sole.
    private val workSole=arrayOf(
        "#dbbbbbd#",
        "#dbrgbbbd#",
        "#rggrgggr#",
        ".########."
    )
    // Support the original 5x5 knee plate and 7x3 cuff even at full reach.
    private val workGaiter=arrayOf(
        ".#dhhh#.",
        "#dhccch#",
        "#bhhllh#",
        "#dbbbbd#",
        ".#rggd#.",
        ".#dbbd#.",
        ".#dbbbd#",
        ".#rgrrd#",
        ".#dbbbd#"
    )
    private val workEdge=arrayOf(".###.","#ddd#","#ddd#","#ddd#",".###.")
    private val workSleeve=arrayOf("lll","ccc","hhc")
    private val workSeam=arrayOf("..ll.","chlmc","hcglh",".drg.","..#..")
    private val workSweep=arrayOf(
        ".......#gg#",
        "......#rlc#",
        ".....#llch#",
        "....#lcc##",
        ".###cch#",
        "#gllch#",
        ".#rch#",
        "..###"
    )
    private val workStream=arrayOf(
        "........#gg#",
        "......##rlc#",
        "...###llcch#",
        "###llcchh##",
        "#glchh###",
        ".#rch#",
        "..###"
    )
    private val workFold=arrayOf(
        ".....#gg#",
        "....#rlc#",
        "...#lcch#",
        "..#lcch#",
        "..#chh#",
        ".#lcc#",
        ".#grch#",
        "..###"
    )
    private val wrist=arrayOf(
        "..#mmg#",
        ".#gggr#",
        ".#rgg#"
    )
    private val skirt=arrayOf(
        "...#hccccccccllllc#",
        "...#hhcccccccclllc#",
        "..#hhccccccccccllc#",
        "..#hdggggwwgggggrd#",
        "..#hdrrrgwwgrrrrrd#",
        ".#hhhhhccgghccccllc#",
        ".#hccccchhhcccccccl#",
        "#llcchh###hhccclllcc#",
        "#ccch##...###cccccch#",
        ".###.........#######"
    )
    private val kneecap=arrayOf(
        "...##########",
        "..#hhcccclll#",
        ".#hhccchhhh#",
        "#ddd######",
        "#ddbgggd#",
        "#dbddddd#",
        ".######"
    )
    private val stride=arrayOf(
        "..#########",
        ".#lccccccll#",
        "#ccccchhhcc#",
        "#hhhhhhhhhh#",
        ".######mmg#",
        "....#ddbbd#",
        "....#gggrd#",
        "....#bbdd#",
        "....#ddd#"
    )
    private val flyaway=arrayOf(
        "........#####",
        "##....##lllc#",
        "#l####llccch#",
        ".#llllcchhh#",
        "..##chhh###",
        ".#lc####",
        ".###"
    )
    private val wetHem=arrayOf(
        "........#######",
        "......##llccch#",
        "....##llccchhh#",
        "..##llccchhh##",
        "##llccchhh##",
        "#cchhhh###",
        ".#hch##",
        "..###"
    )
    private val searchingToe=arrayOf(
        ".#dbbd#...",
        "#dbggd#...",
        "#rdbbbb##.",
        ".#rgbbbbd#",
        "..##rgggr#",
        "...#######"
    )
    private val raisedToe=arrayOf(
        "......###",
        "..##.#gr##",
        ".#db#bbgr#",
        "#dbbbbgr#",
        "#rgggr##",
        ".#####"
    )
    private val pivot=arrayOf(
        "##dbdd#",
        "#rgbbbd##",
        ".##rggggr#",
        "...#######"
    )
    private val boot=arrayOf(
        ".#dbdd#",
        "#dbbbbd##",
        "#rggggggr#",
        "##########"
    )
    // The copper welt rolls from heel to ball, then disappears behind
    // the trailing toe. Each lowest row contains the original sole pin.
    private val heelStrike=arrayOf(
        ".#dbdd#...",
        ".#brgb###.",
        "#dbbbbdrg#",
        "#rgggggr##",
        "######...."
    )
    private val flatSole=arrayOf(
        ".#dbdd#...",
        "#drgbbd##.",
        "#rgggrggr#",
        "##########"
    )
    private val rollingHeel=arrayOf(
        ".#dbdd#...",
        "#drgbbd#..",
        "#rgbbbbd#.",
        ".##rggggr#",
        "...#######"
    )
    private val pushOff=arrayOf(
        ".#dbbd#..",
        "#dgrbb#..",
        "#rbbbbd#.",
        ".#rggbb#.",
        "..#rrggg#",
        "...######"
    )
    private val tucked=arrayOf(
        ".#ddbd#.",
        ".#brgb#.",
        ".#gbbbd#",
        ".#rgbbd#",
        "..#rggg#",
        "...#####"
    )
    private val swingThrough=arrayOf(
        ".#ddbd#...",
        "#drgbb##..",
        "#bbbbbbr##",
        "#rgggbbgr#",
        ".#####.###"
    )
    private val highToe=arrayOf(
        ".#ddbd#...",
        ".#brgb#...",
        "#dbbbb####",
        "#bbbrgggr#",
        "#rgggr###.",
        "######...."
    )
    // Arcfall. The leading boot turns up to meet the ground, then
    // spreads at touch. The trailing toe is still pointing down.
    private val foldedThigh=arrayOf("#","l","c","c","h","h","#")
    private val turnedCalf=arrayOf("#","r","b","b","d","#")
    private val laces=arrayOf("#drggd#","#bgrbd#","#drdbd#")
    private val binding=arrayOf("#ddrgd#","#dddbd#","#dbbdd#")
    private val bentKnee=arrayOf(".#####","#hcchd#","#dgrrd#","#dbbd#",".#####")
    private val catchKnee=arrayOf(".#####","#lccll#","#dmmms#","#drggd#",".#####")
    private val hangingBoot=arrayOf(
        ".#dbbd#",
        ".#brgb#",
        ".#rgbbd#",
        "..#rbbd#",
        "..#rgrd#",
        "..#rggg#",
        "...####"
    )
    private val catchingBoot=arrayOf(
        ".#dbd#####",
        ".#bgr##gg#",
        "#dbbbbgr#",
        "#rgggr##",
        "######"
    )
    private val catchFoot=arrayOf(pushOff,tucked,hangingBoot,hangingBoot,swingThrough,
        highToe,catchingBoot,heelStrike,flatSole,flatSole)
    private val trailFoot=arrayOf(hangingBoot,hangingBoot,tucked,tucked,pushOff,
        pushOff,pushOff,rollingHeel,flatSole,flatSole)
    private val trailVent=arrayOf(
        "........####",
        "......##lhh#",
        "....##lcchh#",
        "...#lccchhc#",
        ".##lcchhhc#",
        "#llcch#lc#",
        ".#gr##dg#",
        "..##..##"
    )
    private val loftVent=arrayOf(
        ".##",
        ".#l###",
        "..#llc#####",
        "##grlcllcch#",
        "#lcchhhcccch#",
        ".##ghhhhcchh#",
        "...####glccch#",
        ".......##cclc#",
        ".........#cch#",
        "..........#hh#"
    )
    private val risingFork=arrayOf(
        ".###",
        "..#lg##",
        "###lllc#",
        "#glcchcc#",
        ".##hh#hc#",
        "...##.#h#"
    )
    private val flipFork=arrayOf(
        "....####",
        "..##gllc#",
        "##lllcch#",
        "#gcchhh#",
        ".##llc#",
        "#lg###",
        ".##"
    )
    private val dropFork=arrayOf(
        "....#ll#",
        "...#llc#",
        "..#lcch#",
        ".#lchhc#",
        "#lg##ch#",
        ".##.#g#",
        "....##"
    )
    private val flightCuff=arrayOf(".#ccl#","#hcccl#","#ddmm#",".#rgd#","..###")
    private val balancingHand=arrayOf("..#g#.##",".#gw##gg","#mgggg##","#mrrggg#",".###rr#.","....##..")
    private val bracedHand=arrayOf("..####..",".#ggwg#.","#mgggrg#","#mr#rg#.",".##.#r#.",".....#..")

    private val walkSoles=arrayOf(heelStrike,flatSole,flatSole,flatSole,rollingHeel,pushOff,
        pushOff,tucked,tucked,swingThrough,highToe,highToe)
    private val runSoles=arrayOf(heelStrike,flatSole,flatSole,rollingHeel,pushOff,tucked,
        tucked,tucked,tucked,swingThrough,highToe,highToe)
    private val sleeve=arrayOf(
        ".....#####",
        "....#llcc#",
        "...#ccch#",
        "..#mbhh#",
        ".#ggbb#",
        "#wrgg#",
        "#ggg#",
        ".###"
    )
    private val fist=arrayOf(
        ".######",
        "#clllcc#",
        "#chhmmgg#",
        "#hhdggwg#",
        ".##dgggr#",
        "...####"
    )
    // Climbing coat streams out over the trailing heel. The forward
    // knee tucks against the harness while the other boot swings free.
    private val flare=arrayOf(
        "....############",
        "...#hhccclllccch#",
        "...#hhcccccccchh#",
        "..#chhhhcccchhhhc#",
        "..#chhhhhcchhhhcc#",
        "..#chhhhhccchhhhcl#",
        ".#hc#####ggg#####c#",
        ".#hc#ggggwwggggg#ch#",
        ".#hchhhccgggccllccc#",
        "#hchhhhcchhhcccclllc#",
        "#lchhccc####cccllccc#",
        "#cchhhh#....#ccccchh#",
        "#hhh###......######",
        "####"
    )
    private val calf=arrayOf(
        "....#######",
        "...#ccchhh#",
        "..#hhchhh#",
        "..#ddhhh#",
        ".#ddbd##",
        ".#gggr#",
        ".#bbdd#",
        "#dbbd#",
        "#dbdd#",
        "#dddd#",
        ".####"
    )
    private val bent=arrayOf(
        "...########",
        "..#cclllclc#",
        ".#cccccchhc#",
        "#chhh####mm#",
        ".####ddbbgd#",
        "....#ddggr#",
        "....#dbbd#",
        "....#dddd#"
    )
    private val harness=arrayOf(
        "....#######",
        "...#hcllllc#",
        "..#hhclcchhc#",
        ".#hcchhchhh#",
        ".#rgghhmm##",
        "#bdggggrr#",
        "#bggwrgggg#",
        "#dggrrddgg#",
        "#bgd#####",
        ".##"
    )
    private val ratchet=arrayOf(
        ".#####",
        "#ggwgg#",
        "#g#smg#",
        "#rmm#r#",
        "#rrggr#",
        ".#####"
    )
    private val hang=arrayOf(
        ".......##",
        "......#sg#",
        "......#mg#",
        ".....#wggg#",
        ".....#gggr#",
        ".....#rgg##",
        "....#msmm#",
        "....#llch#",
        "...#lcchh#",
        "...#cchh#",
        "..#gchh#",
        ".#gggr#",
        "#ggwgr#",
        "#dgrr#",
        ".####"
    )
    private val reach=arrayOf(
        "........##",
        ".......#sm#",
        ".......#mg#",
        "......#wggg#",
        "......#gggr#",
        "......#rgg##",
        "......#msm#",
        "......#lcc#",
        "......#cch#",
        ".....#lcch#",
        ".....#cchh#",
        "....#clch#",
        "....#cchh#",
        "...#ccch#",
        "...#mhh#",
        "..#ggg#",
        ".#wggg#",
        "#gggr#",
        "#rgr#",
        ".###"
    )
    private val haul=arrayOf(
        "........##",
        ".......#sm#",
        "......#wggg#",
        "......#gggr#",
        "......#rrg##",
        "......#msmm#",
        "......#llcc#",
        "....###lccch#",
        "..##gg#ccchh#",
        ".#wgggmmhhh#",
        "#gggrrhh###",
        "#rgr####",
        ".###"
    )
}
