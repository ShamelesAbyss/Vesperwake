# World Forge · Comparing one seed

Choose **New expedition**, enter seed **142**, leave size at **Medium** and open **Style**. Select a card, then inspect **Surface**, **Biomes**, **Depths** or **Climate**. Each sample represents one column in a 4,096 × 1,024 world. The surface view samples the highest floating stone it finds at each longitude. Underground openings use sixteen depths per column. Hidden rewards and boss locations stay hidden.

## What changes on seed 142

| Style | Wet columns out of 160 | Highest sampled row | Underground openings out of 2,560 |
| --- | ---: | ---: | ---: |
| Continental | 41 | 278 | 153 |
| Watershed | 57 | 283 | 142 |
| Overdrive | 40 | 243 | 221 |
| Archipelago | 56 | 284 | 152 |
| Highlands | 41 | 234 | 173 |
| Deep Country | 41 | 278 | 557 |
| Celestial Frontier | 41 | 262 | 178 |
| Masons’ Road | 41 | 278 | 153 |
| Cold Expanse | 42 | 278 | 152 |

Rows count downward from the sky. Deep Country changes the ground beneath the route while retaining the original shoreline. Masons’ Road changes the forests, deposits and frequency of watchfires. Its canopy check found trees in 147 of 800 neighboring columns, compared with 136 for Continental.

## Android views rendered on the host

These screenshots use the Android views with exported Rust survey data. They illustrate layout and sample differences. They do not establish device performance or Android JNI behavior.

| Archipelago on the wide layout | Compact settings |
| --- | --- |
| ![Archipelago with a Hero and measured world preview](gallery/forge/forge-wide-islands.png) | ![Compact rules and Permanent Death option](gallery/forge/forge-tiny-advanced.png) |

| Highlands | Deep Country |
| --- | --- |
| ![Snowy highland ridges](gallery/forge/vista-fold-preset-2.png) | ![Underground samples](gallery/forge/vista-fold-caves-3.png) |

To reproduce the custom world, use **World codes** to copy a configuration or save a favorite. Loading a code clears Permanent Death. Choose the Hero and confirm the oath separately. To retrieve a custom world's configuration later, choose **Manage** in the world library, open the entry and tap **Copy Forge code**.
