// SPDX-License-Identifier: Apache-2.0
#include "eidolith_strict_present.hpp"
#include <cassert>
using eidolith::strict_present::Retirement;
int main(){
 Retirement blank(8);
 assert(blank.noOwnershipStarted());
 assert(!blank.requestClose(7) && !blank.canDestroy());
 assert(blank.requestClose(8) && blank.canDestroy() && !blank.acquire());
 Retirement clean(9);
 assert(clean.acquire()); assert(!clean.noOwnershipStarted()); clean.presented(2,true,true);
 assert(clean.acquire()); clean.presented(3,true,true);
 assert(clean.requestClose(9) && !clean.canDestroy());
 assert(!clean.fenceObserved(1) && clean.fenceObserved(2) && !clean.canDestroy());
 assert(clean.fenceObserved(3) && clean.canDestroy() && !clean.fenceObserved(3));
 for(bool accepted:{false,true}){
   Retirement unsupported(9); assert(unsupported.acquire());
   unsupported.presented(2,accepted,false);
   assert(unsupported.requestClose(9) && !unsupported.canDestroy() && !unsupported.fenceObserved(2));
 }
 Retirement lost(9); assert(lost.acquire() && lost.requestClose(9) && !lost.canDestroy());
}
