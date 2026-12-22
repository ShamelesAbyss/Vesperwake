# The chimes and the wax garden

After you choose a blight at the Chime, look for a band of violet spires or amber buds on unbroken ground. These mark the Hollow Choir and Honey Saint summon sites. A natural ledge can become a place to prepare for the fight.

1. Stand on the marked ground with one Lumen in your pack and an empty space immediately to your right. Tap **Seal seam**. The new lamp quiets the summon site and the buds open.
2. In Nullbloom, **Echo** costs one stone. It raises an ordinary Chime lift from 30 to 75 ticks. Bring at least three stone so the Choir still has its two.
3. In Gilded Rot, **Wax** costs one moss and heals up to 20 Life. Bring two moss so the Saint still has one, plus one earth and one stone for the offering.
4. Both preparations grant guard for 30 seconds and one extra life when a duel begins during that time. A previous victory against the corresponding boss raises the duration to 45 seconds. Guard shares the field dressing slot. Let a current dressing finish first.
5. Mine the lamp to recover the Lumen and reveal the challenge on the same ledge. The summon still costs its full offering. Leaving the lamp in place keeps the garden available on your return.

The lamp protects a small section of the seam, within two columns at lamp height. A wall between you and the lamp blocks brewing. The lamp and victory history persist across saves. An active preparation expires on reopening and its materials stay spent. This is a local change to an existing seam, with no distant blight propagation.

## Repeatable route

In a fresh Tiny Overdrive world on seed **1963716225**, follow the [expedition itinerary](../app/src/androidTest/assets/nightfall-route.txt) through `walk 188`, just before `duel oath`. Choose **Chime / Null** or **Chime / Rot** at `oath`. The ledge is at column 188 on row −30. The lamp sits at column 189 on row −31. After lighting it, step west by one column to stay under its protection, then one more to find an exposed site. Return before mining it.

The [Rust route](../engine/eidolith/tests/nightfall.rs) branches at the earned station before and after both victories. It checks stale commands, payment, range, lamp recovery, reloading, exact expiration, lift height and the difference in starting duel life. A separate damage fixture checks healing. Both endings are earned with and without paying for a preparation on the main route.

```sh
cargo test --locked --manifest-path engine/eidolith/Cargo.toml --release --test nightfall both_blights
```

## Engine boundary

Only idle WLD1 word 19 with high half `0x4257` describes a seam. Bits 0–2 encode lamp offset plus two, or five for an exposed seam. Bits 3–7 identify the habitat. Bits 8–12 select rooted faces from west to east. Bit 13 records the corresponding victory and bit 14 indicates insufficient surplus above the required offering. A duel continues to use word 19 for its attack effect. Rust advertises actions 97 and 98 through the existing action word 26. The renderer can omit the 47-quad garden under pressure without changing the actions or covering HUD capacity.
