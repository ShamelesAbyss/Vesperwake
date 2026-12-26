// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

/** Original, hand-painted action art. Three stamps per row, one space
 * between stamps. A dot is clear. Every inked texel is fully opaque.
 * Decode at button construction only, never while dragging or aiming. */
internal object AureliaActionArt {
    const val SIZE=36
    private val palette=IntArray(128).apply {
        this['#'.code]=0xff211634.toInt()
        this['n'.code]=0xff332240.toInt()
        this['d'.code]=0xff523454.toInt()
        this['r'.code]=0xff713b4b.toInt()
        this['b'.code]=0xff984532.toInt()
        this['o'.code]=0xffca6236.toInt()
        this['c'.code]=0xffe8843d.toInt()
        this['a'.code]=0xffffa541.toInt()
        this['g'.code]=0xffffc765.toInt()
        this['y'.code]=0xffffdc84.toInt()
        this['h'.code]=0xfffff1b8.toInt()
        this['w'.code]=0xfffffce9.toInt()
        this['s'.code]=0xffd8f9ff.toInt()
        this['i'.code]=0xff98d9ef.toInt()
        this['l'.code]=0xff6e9dc7.toInt()
        this['t'.code]=0xff42609c.toInt()
        this['u'.code]=0xff314270.toInt()
        this['j'.code]=0xff144a61.toInt()
        this['e'.code]=0xff167575.toInt()
        this['q'.code]=0xff2aa88f.toInt()
        this['m'.code]=0xff54e4c1.toInt()
        this['f'.code]=0xffb4ffe0.toInt()
        this['v'.code]=0xff6441a9.toInt()
        this['p'.code]=0xff944bcf.toInt()
        this['x'.code]=0xffcf64f7.toInt()
        this['P'.code]=0xffff8bea.toInt()
        this['L'.code]=0xffffcbfa.toInt()
        this['R'.code]=0xffdc4b59.toInt()
        this['C'.code]=0xffff7672.toInt()
        this['O'.code]=0xffffab87.toInt()
    }
    private val rows=arrayOf(
        // Hook     |     Guard     |     Ward
        ".................................... .................................... ....................................",
        "..................###########....... .................##................. ...............................#....",
        ".................#twwwwwwwwwl#...... ...............##wh##............... ..............................#v#...",
        "...............##wwwwwwwwwwlw##..... ........#....##wwaahh##............. ................##..........##vv#...",
        "..............#wwwwwiiiiiilwllw#.... .......#w####wwhhccaahh#####........ ........#......#PP#........#vvv#....",
        ".............#wwwwiiiiiillwlllww#... ....####wwwwwhhccccccaahhhhh####.... .......#L#.....#PP#.......#vpvv#....",
        ".......#....#iwwiitttttllwllllww#... ...#hwwwwwwhhccccdcccccaaaahhhhh#... .......#L#......##.......#vppLv##...",
        "......#h#....#########llwlllliis#... ...#hhhhwhcccccddjddcccwcccaaahh#... .....##LLL##........#...#vppLvv#v#..",
        ".....##h##..........#uullslliiist#.. ...#hhccwccccddqqmjjddcccccccchh#... ....#LLLwLLL#.....##v#.#vppLvvvvv#..",
        "....#hhwhh#........#uuwwllsstiisi#.. ...#hhccdddddqqqmyjjjjddddddcchh#... .....##LLL##....##vv#.#vpppLvvvvp#..",
        ".....##h##........#uuwwwlllutiiis#.. ...#hhccdqqqqqmmqcjjjjjjjjjdcchh#... .......#L#.....#vvvv##vppxLpvvvp#...",
        "......#h#........#uuwwwlllu##tiist#. ...#hhccdqmmmmqqyhcjjjjjjjjdcchh#... .......#L#...##vvvv#vvvpxLpvvvpp#...",
        ".......#.........#uwwwlluu#.#tiist#. ...#hhccdqqqqqqqyhcjjjjjjjjdchah#... ....#...#..##vvvvvvvvvpxxppvpppv#...",
        "..........###...#uwwwlluu#..#ttist#. ...#rhhcdqqqqqqyhhhcjjjjjjjdchar#... ...#x#...##vvvvvvvvvvPPxxpppppp#....",
        ".........#nnn#.#uwwwlluu#...#ttst#.. ....#hhccdqqqqqyhhhccyjjjjjdchh#.... ....#...#vvvvvvvvvxPPPPxpppppxv#....",
        "........#nnyhn#uwwwlluuu#...#ttst#.. ....#hgccdqqqyyhhhhhhhccyjdcchh#.... .......#vvvLLLLLvvPPPPxxpppxxpv#....",
        "........#noyyhnwwwlluuu#...#ttst#... ....#hgccdqyyyyyhhhhhccyjjdcchh#.... .......#pxxxLxxxLvvPxxxppxxLpvv#....",
        "......###dddyyhnwlluuu#....#ttst#... ....#hgccdeqyyyyyhhcccyjjedccah#.... ......#pxxxxLxxxxLvvxxxxxxLxpv#.....",
        ".....#nnnadddyyhnluuu#.....#tst#.... ....#hhgcdeeeyyyycccyjjeeedcaah#.... .....#pxxPPLLLPPxxLvvxxxxLxpvv#.....",
        "....#ncccdadddyyhnuu####...#t##..... ....#hhgcdqeeeqyycccyjeeeddcaah#.... ....#pxxPPPLwLPPPxxpvvxLLxppv#......",
        "...#nccgggdadddyyynnnnnn##..#....... ....#rhgccdeeeeyyccyeeeeedccaah#.... ....#pxxPPLLwLLPPxxpvvLxxppv#.......",
        "...#nhoccccdaddoyyocccccnn##........ .....#hhgcdeeeeeyccyeeeeddcaahr#.... ....#pxxPLLwwwLLPxxpvvxxxpp#..#.....",
        "..#ncchobbbbdadooooogghoccnn#....... .....#rhhgcdeeeeycyeeeeedccaah#..... ...#pxxLLwwwwwwwLLLxpvvxpp#..#w#....",
        ".#nccgcob###nnhnooghocchocccn#...... ......#hhhgdeeeeeyyeeeeddcaahr#..... ...#pLLLLLLwwwLLLLxppvvpp##...#.....",
        ".#ncgccb#.#nccchocccobccoggcb#...... ......#rhhgcdeeeeyeeeeddccaah#...... ...#pLxLLLLLwLLLPxxppvvv##s#........",
        ".#nchocb##nccggcocbbb#nbccgcb#...... .......#hhhgcdeeeeeeeddccaahr#...... ...#vpLxPLLLwLLPPxxpvvv###s##.......",
        "..#nchocn#ncgcccbb###.##hogcb#...... .......#rhhhgcddeeeddcccaahr#....... ....#pLxxPPLLLPPxxppvv##sswss#......",
        "..#nccocbnncccbb##...##nnhocb#...... ........#rhhhgccdeddccaahrr#........ ....#ppLxxxLLLxxxpppvv#.##s##.......",
        "...#ncgchonnbb#######nncccocb#...... .........#rhhhgccdccaaahrr#......... ....#vppLxxxLxxxpppvv#...#s#........",
        "...#nccgghocnnnnnnnnnhocggccb#...... ..........##rhhggcaaahhr##.......... ....#vvppLLpLpppppvv#.....#.........",
        "....#ncccgochocchocccchocccb#....... ............#rhhhgaahrr#............ .....#vvpppLLLpppvv#................",
        ".....#nbcccgghogghogggcocbb#........ .............##hhahhrr#............. ......##vvvpppvvvv#.................",
        "......##nbccccocccoccccbb##......... ...............#rhrr##.............. ........##vvvvv###..................",
        "........##nbbbbbbbbbbbb##........... ................##r#................ ..........#####.....................",
        "..........#############............. ..................#................. ....................................",
        ".................................... .................................... ....................................",
        // Interact     |     Jump     |     Mount
        ".................................... .................................... ....................................",
        ".................................... .................................... ....................................",
        "...............###............#..... ................#####............... ....................................",
        "..............#wwb#..........#w#.... ...............#wwwww#.............. ....................................",
        ".....#.......#hhghb####.....##w##... ..............#wwwwwww#............. .....##.............................",
        "....#h#...####hgggb#wwb#...#wwwww#.. ............##wwwwwhwww#............ ....#oo###...................##.....",
        "...##h##.#wwb#hggabhhghb#...##w##... ...........#wwwwwwwhhwww#........... ...#ohhhhg#...............###oo#....",
        "..#hhwhh#hhghbhggabhgggb#....#w#.... ..........#wwwwwhhhhhhwww##......... ...#ohggghg#.............#oggggg#...",
        "...##h###hgggbhyyabhggab####..#..... .........#wwwwwhhchhhhhwwww#........ ..#ohggrrghg#...........#ogggggg#...",
        "....#h#.#hggabhggabhggab#wwb#....... ........#wwwwhhhcccchhhhwwww#....... ..#oggrrrrhg#......####.#gggrrroo#..",
        ".....#..#hggabhggabhyyabhhghb#...... ......##wwwwhhccccrcchhhhhwww#...... ..#ooorcrrghh######hhhh#gggrrrroo#..",
        "........#hyyabhggabhggabhgggb#...... .....#wwwwwhhccccr#rccchhhhwww#..... ..#ooorrcrrgghhhhhhvggggggrrcrroo#..",
        "........#hggabhggabhggabhggab#...... ....#wwwwwhhcccrr#.#rrcchhhhwww#.... ...#oorrcrrrgggggggggggggrrcrroo#...",
        ".....#..#hggabhggabhggabhggab#...... ...#wwwwwhhcccr##...##rcchhhhwww#... ..#roorrrcccrrgggggggrrrrrcrrroo#...",
        "...##b#.#hggabhggabhggabhyyab#...... ..#hwwwhhhcccr#.......#rccchhhwwh#.. ..#rooorrrrrcccccrrrrrrcccrrrroo#...",
        "..#bghh##hggabhggabhggabhggab#...... ..#chwhhcccrr#.........#rrcchhhhc#.. ..#rooorrrrrrrrdyyyddccrrrrrroorr#..",
        "..#bghhhbhgggghgyyyyygggggbbb#...... ..#ccchcccr##...#####...#rrccchcr#.. ..#rooorroooooryrhrydrrrrrroooorr#..",
        "...#bghhgbggyyyyyyyyyyyyggggb#...... ..#rcccccr#....#fffff#...#rrccccr#.. ..#rroooovvvvooyrrrydrrrrooooorrr#..",
        "...#bghhhgggyyyyyyyyyyayggggb#...... ..#rrrcrr#....#fffffff#...##rrcrr#.. ..#rrrovvvvvvvvdyyyddoooooooovrrr#..",
        "....#bghhhggyyyyyyyyaayyggggb#...... ..#f#rr##...##fffffmfff#....#rr##... ..#rrvavvxxxxxxdgooddxvvooovvarrr#..",
        "....#bgghhccccyyyyyayyyggggbb#...... ..#f###....#fffffffmmfff#....##m#... ..#rrvvavvvvvvvdggoddvvvvvvvavrrr#..",
        "....#bbgghhhyycyyyyayyyggggbb#...... ..#f#.....#fffffmmmmmmfff##...#m#... ..#rrrvavvvvvvvdgooddvvvvvvvavvrr#..",
        ".....#bggghhhyycyyyayyyggggbb#...... ..#f#....#fffffmmemmmmmffff#..#m#... ...#rrraaaaaaaadggoddaaaaaaavvvr#...",
        ".....#bbggghhyyyyyyayyggggbb#....... ...#....#ffffmmmeeeemmmmffff#.#m#... ....#rrvvvvvvvggggggggvvvrrrrrrr#...",
        "......#bbbghhhyyyyyyygggggbb#....... ......##ffffmmeeeejeemmmmmfff##m#... .....#rrvvvvvggrrrrrrggrrrrrrrr#....",
        ".......#bbbghhyyyyyygggggbb#........ .....#fffffmmeeeej#jeeemmmmfff##.... ......#rrrrrrgrr####rrg########.....",
        "........#bbbhhyyyyygggggbb#......... ....#fffffmmeeejj#.#jjeemmmmfff#.... .......######gr#....#rg#............",
        ".........#bbddddrrrrddddbb#......... ...#fffffmmeeej##...##jeemmmmfff#... ............#gr#....#rg#............",
        "..........#dhhhrssmmrhhhd#.......... ..#mfffmmmeeej#.......#jeeemmmffm#.. ............#gr#....#rg#............",
        "..........#daaarmmmmraaad#.......... ..#emfmmeeejj#.........#jjeemmmme#.. ............#grr####rrg#............",
        "..........#daaareeeeraaad#.......... ..#eeemeeej##...........#jjeeemej#.. ............#ghhhhhhhgg#............",
        "..........#dabbrreerrbbad#.......... ..#jeeeeej#..............#jjeeeej#.. .............#gggggggg#.............",
        "...........#ddddrrrrdddd#........... ..#jjjejj#................##jjejj#.. ..............########..............",
        "............############............ ...##jj##...................#jj##... ....................................",
        ".................................... .....##......................##..... ....................................",
        ".................................... .................................... ....................................",
        // Use     |     Attack     |     Smart Cursor
        ".................................... .................................... ....................................",
        "............###..................... .................................... ....................................",
        "..........##www###.................. .................###................ ...#########............#########...",
        ".......###wwssswws###............... ..............###wwo#............... ..#wwwwwwwwg#..........#gwwwwwwgg#..",
        ".....##swwssssssswwws##..###........ ............##owwoo#................ ..#wggggggggo#.........#ggggggwggo#.",
        "....#swwsssssssssssswws##nnn#....... .........###owwho##................. ..#wggggggggo#.........#ggggggwggo#.",
        ".....##lssiiisssssssssgwrrrnn#...... ........#howwhh##................... ..#wggoooooo#...........#ooooowggo#.",
        ".......###ulliiisssssgghboornn#..... .......##hwhh##..................... ..#wggo#####.............#####wggo#.",
        "..........##uuuliissbghghbwonn#..... ......#hhwhh#....................... ..#wggo#.......###...........#wggo#.",
        "............##uuuliighgddhhwnn#..... .....#ohwhho#....................... ..#wggo#.....##jjj####.......#wggo#.",
        "..............#uuuughgdsmdchb#...... ....#oowhho#........................ ..#wggo#...##jfffjffff##.....#wggo#.",
        ".........#.....##ubbggdmmdcccb#..... ....#owhho#..................#...... ..#gggo#.##jffjjjqjjjfff##...#gggo#.",
        "........#h#......#rbbccddcccbs#..... ...#ohwho#..................#s#..... ...#oo#.#jffwwqqqyqqqjffff#...#oo#..",
        ".......##h##....#nrgbbcccccbss#..... ...#hwho#....................#...... ....##.#jfffwwmmmyymmqjffff#...##...",
        "......#hhwhh#..#nrgoobbcccbssss#.... ..#ohwho#.......................#... ......#jfffjqmmuyyyummqjffff##......",
        ".......##h##..#nrgooooubcbllsss#.... ..#owho#.......................#c#.. .....#fffffjqmuuywyyumqjffffff#.....",
        "........#h#..#nrgoooornubulllsss#... ..#ohh#........................#c#.. ....#ffffffjqmuyywyyymqjfffffff#....",
        ".........#..#nrgoooorn##uuullsss#... ..#hho#.......................#cy#.. ...#ffffffjqmyywwwwwyyyqjfffffff#...",
        "............#rgoooorn#..#uuullss#... ..#hh#........................#cy#.. ..#jiiiiiiijqmyyywyyymqjiiiiiiijj#..",
        "...........#rgoooorn#....#uullsss#.. ..#ho#.......................#cyc#.. ...#jiiiiiijqmuuywyyumqjiiiiiijj#...",
        "..........#rgoooornn#.....#uulsls#.. ..#o#........................#cyw#.. ....#jiiiiijqmmuyyyummqwiiiiijj#....",
        ".........#rgaooornn#.......#ulsll#.. ...#........................#cyyw#.. .....#jjiiiijqmmmyymmqjiiiijjj#.....",
        "........#rgboaornn#....#....#ulsl#.. ....#.......................#cyw#... ......#jjiiiijqqqyqqqjiiiijj##......",
        ".......#ngaoboann#....#m#...#ulsu#.. ...#y#.....................#cyyw#... ...###.##jjiiijjjqjjjiiijjj#..###...",
        "......#ngboaobnn#....##m##...#us#... ....#.....................#hyyw#.... ..#ggg#..#jjjiiiijiiiijjjj#..#ggg#..",
        "...###ngaoboarn#....#mmwmm#..#ul#... .........................#chyyw#.... ..#wggo#..#jjjjjjjjjjjjj##...#wggo#.",
        "..#yyygboaobrn#......##m##....#u#... .......................##hhwhh#..... ..#wggo#...##jjjjjjjjj##.....#wggo#.",
        "..#yhyyoboarn#........#m#.....#u#... .....................##cyyyhw#...... ..#wggo#.....####jjj##.......#wggo#.",
        "..#yyhyyobrn#..........#.......#.... ...................##ccyyyyh#....... ..#wggo#.........###.........#wggo#.",
        "..#nyyhyyrn#........................ ...............####ccyyyyyw#........ ..#wggo#####............######wggo#.",
        "..#nryyhyn#......................... ............###ccyyyyyyyww#......... ..#wwwwwwwwg#..........#gwwwwwwggo#.",
        "...#nryyy#.......................... ...........#ccyyyyyyywww##.......... ..#gggggggggo#.........#gggggggggo#.",
        "....#nnn#........................... ............#####yyww###............ ..#gggggggggo#.........#gggggggggo#.",
        ".....###............................ .................####............... ...#oooooooo#...........#oooooooo#..",
        ".................................... .................................... ....########.............########...",
        ".................................... .................................... ....................................",
        // Aim mode     |     Target lock     |     Auto select
        ".................................... .................................... ....................................",
        "................####................ .................................... ......................#.............",
        "...............#whhb#............... ...########..............########... .....................#e#............",
        "...............#wggb#............... ..#eeeeeeee#..###########eeeeeeee#.. .....................#we#...........",
        "............####wggb###............. ..#ewwwwwmm#.#tttttttttt#emwwwwwm#.. ....................#ewm#...........",
        "..........##uuuuwggbuuu##........... ..#ewmmmmmm##ttiiiiiiiittemmmmmwm#.. ........#...........#mwme#...##.....",
        ".........#uuiiiwwggbiiiuu#.......... ..#ewm######ttssssssssiitt####ewm#.. .......#h#.........#emwmm#..#hh#....",
        "........#uuiiwwwwggbiiiiuu#......... ..#ewm#...#ttssssssssssiitt#.#ewm#.. .......#h#.........#ewwwme#.#hh#....",
        ".......#uiiwwwwwwggbjjiiiiu#........ ..#ewm#..#ttsssiiiiiissssitt##ewm#.. .....##hhh##......#emwwwmmm####.....",
        "......#uiiwwww##wggb##jjiiiu#....... ..#emm#.#ttsssiittttttssssitt#emm#.. ....#hhhwhhh#.....#emwwwmmmmmme##...",
        ".....#uuiwww##.#wggb#.#jjiiuu#...... ..#emm#.#tsssiitt####ttissiit#emm#.. .....##hhh##....##mmmwwwwwwwwwmme#..",
        ".....#uiwww#...#wggb#..#jjiiu#...... ...###..#tssiitt#....#ttiiiit####... .......#h#....##mmmwwwwwwwwwmmee#...",
        "....#uiiww#....#bbbb#...#jiiiu#..... ........#tssiit########tiiiit#...... .......#h#...#mmmwwwwwwwwmmeee##....",
        "....#uiwww#....##o##.....#jiiu#..... .......#gwggggggggggggggggggt#...... ........#..###eemmmmmwwwmmeee#......",
        "....#uiww#....#ooyoo#....#jiiu#..... ......#ggwhhhhhhhhhhhhhhhhhgg#...... ..........#ss###eeeemmwwmee##.......",
        "..###uwww#####oyywyyo#.###jiiu####.. ......#wwwwwhhhhhhhhhhhhhhhag#...... ..........#ss#..#hheemwwmee#........",
        ".#whhhhhhhhhb#oywwwyo##whhhhhhhhhb#. ......#gywyyyyyyyynyyyyyyaaag#...... ...........##..#hhhycemwme#.........",
        ".#wgggggggggboywwwwwyo#wgggggggggb#. ......#gywyyyyyynnnnnyyaaaaag#...... ..............#hhhycremwme#.........",
        ".#wgggggggggb#oywwayo##wgggggggggb#. ......#gyhyyyyyrnnnnnraaaaaag#...... ............##hhhycrrremee#.........",
        ".#bbbbbbbbbbb#oyywyyo##bbbbbbbbbbb#. ......#gyhyyyyynnnnnnnaaaaaag#...... ...........#yyhhycrrrr#mee#.........",
        "..###uiij####.#ooyoo#..###jiim####.. ......#gyhyyyyrrnnnnnrraaaaag#...... ..........#vyyyycrrrr##ee#.#........",
        "....#uiij#.....##o##.....#jimu#..... ......#gyhyyyyyrnnnnnraaaaaag#...... .........#vLvyyyrrrr#..#e##h#.......",
        "....#uiiij#.....####....#jiimu#..... ......#gyhyyyyyrnnnnnraaaraag#...... ........#vLvvvyyyrr#....#.#h#.......",
        ".....#uiijj#...#whhb#..#jjimu#...... ......#gyhyyyyaannnnnaaaaraag#...... .......#vLvvvcryyy#.....##hhh##.....",
        ".....#uuiijj#..#wggb#.#jjimuu#...... ...####ggyyyaaaannnnnaaaaraag####... ......#vLvvvcrrryy#....#hhhwhhh#....",
        "......#uiiijj###wggb##jjimiu#....... ..#eee#gggaaaaaaaaaaaaaaaaaag#eee#.. .....#vLvvvcrrrr##......##hhh##.....",
        ".......#uiiiijjjwggbjjiimiu#........ ..#emm#ggooooooooooooooooooag#emm#.. ....##vvvvcrrrr#..........#h#.......",
        "........#uuiiiiiwggbiiimuu#......... ..#ewm#bggggggggggggggggggggb#ewm#.. ...#hhvvvcrrrr#..#........#h#.......",
        ".........#uuiiiiwggbimmuu#.......... ..#ewm#bbbbbbbbbbbbbbbbbbbbbb#ewm#.. ...#hhhycrrrr#..#m#........#........",
        "..........##uuuuwggbmuu##........... ..#ewm##bbbbbbbbbbbbbbbbbbbb##ewm#.. ...#chhhrrrr#..#mwm#................",
        "............####wggb###............. ..#ewmeeeee##############eeeeeewm#.. ...#rchhhrr#....#m#.................",
        "...............#wggb#............... ..#ewwwwwmm#............#emwwwwwm#.. ...#rrrhhh#......#..................",
        "...............#wggb#............... ..#emmmmmmm#............#emmmmmmm#.. ....#rrrhh#.........................",
        "...............#bbbb#............... ...########..............########... .....#####..........................",
        "................####................ .................................... ....................................",
        ".................................... .................................... ....................................",
        // Cycle profile     |     Pause     |     Survey
        ".................................... .................................... ....................................",
        ".................................... .................................... ....................................",
        "............#....................... .................................... ...........###.................##...",
        ".........###n###.................... ......#########......#########...... .........##yyy##.............##yy#..",
        "........#nnnjnnn#................... .....#hwwwhhhhh#....#hwwwhhhhh#..... .......##yyyyyyy###.....#.###yyyy#..",
        "....####nnjjqjjnn###############.... ....#bgggggggggb#..#bgggggggggb#.... .....##yyyhhcaayyyy#####d#yyyyhhy#..",
        "...#ghhhnjwwwwmjnhhhhhhhhhhhhhhg#... ....#bcccccccccb#..#bcccccccccb#.... ...##yyyhhhhcaaaaayyydddjdddhhhhy#..",
        "..#gggggnjwmmmmjngggggggggggggggg#.. ....#bbbbbbbbbbb#..#bbbbbbbbbbb#.... ..#yyyhhhhhhcaaaaaaadjjjjjjjdhhhy#..",
        "..#ggggnjqmmmmmqjnggggggggggggggg#.. .....#bbbbbbbbb#....#bbbbbbbbb#..... ..#yhhhhhhhhcaaaaaadjjjjqjjjjdhhy#..",
        "..#ggcccnjqqqqqjnccccccccccccccgg#.. ......#whhyyyc#......#whhyyyc#...... ..#yhhhhhhhhcaaaaaadjjqqmqqjjdhhy#..",
        "..#bggggnjqqqqqjngggggggggggggggb#.. ......#whhyyyc#......#whhyyyc#...... ..#yhhhhhhhhcahhaaadjjqsmmqjjdhhy#..",
        "...#bbbbnnjjqjjnnbbbbbbbbbbbbbbb#... ......#whhyyyc#......#whhyyyc#...... ..#yhhcccchhcaaaaadjjqmmmmmqjjdhy#..",
        "....#####nnnjnnn################.... ......#whhyyyc#......#whhyyyc#...... ..#yhhhhhhhhcaaaaardjjqmmmqjjdhhy#..",
        ".........###n###.....###n###........ ......#whhyyyc#......#whhyyyc#...... ..#yhhccchhhcaaaaardjjqqmqqjjdhhy#..",
        "............#.......#nnnonnn#....... ......#whhyyyc#......#whhyyyc#...... ..#yhhhhhhhhcaaaaaadjjjjqjjjjdhhy#..",
        "....################nnoogoonn###.... ......#whhyyyc#..#...#whhyyyc#...... ..#yhhhhhhhhcaaaaaardjjjjjjjdhhhy#..",
        "...#ghhhhhhhhhhhhhhhnowwwwyonhhg#... ......#whhyyyc#.#m#..#whhyyyc#...... ..#yhhhemmehcaaaaaarrdddjdddmmehy#..",
        "..#gggggggggggggggggnowyyyyongggg#.. ......#whhyyyc###m##.#whhyyyc#...... ..#yhemmeemmmeaaaaarrrrrdmmeeemme#..",
        "..#ggggggggggggggggnogyyyyygonggg#.. ......#whhyyyc#mmwmm##whhyyyc#...... ..#emmeeeeeeemeaaaaarrrreeeeeeeee#..",
        "..#ggcccccccccccccccnogggggonccgg#.. ......#whhyyyc###m##.#whhyyyc#...... ..#eeeeeeeeeeemeaaaarrmeeeeeheeee#..",
        "..#bggggggggggggggggnogggggongggb#.. ......#whhyyyc#.#m#..#whhyyyc#...... ..#eeeehhhhheemeaaaarmeeehhhhhhhy#..",
        "...#bbbbbbbbbbbbbbbbnnoogoonnbbb#... ......#whhyyyc#..#...#whhyyyc#...... ..#yhhhhhhhhceemmeaemeeehhhhhhhhy#..",
        "....#################nnnonnn####.... ......#whhyyyc#......#whhyyyc#...... ..#yhhhhhhhhceeeemmmeeehhhhhhhhhy#..",
        ".............###n###.###n###........ ......#whhyyyc#......#whhyyyc#...... ..#yhhhhhhhhcaeeeeeeeeghhgggghhhy#..",
        "............#nnnjnnn#...#........... ......#whhyyyc#......#whhyyyc#...... ..#yhhhhhhhhcaaaeeeeeaghhhhhhhhhy#..",
        "....########nnjjqjjnn###########.... ......#whhyyyc#......#whhyyyc#...... ..#yhhhhhhhhcaaaaaaaaaghhhhhhhhyy#..",
        "...#ghhhhhhhnjwwwwmjnhhhhhhhhhhg#... ......#whhyyyc#......#whhyyyc#...... ..#yhhhhhhyycyyaaaaaaaghhhhhhyyyo#..",
        "..#gggggggggnjwmmmmjngggggggggggg#.. .....#hwwwhhhhh#....#hwwwhhhhh#..... ..#yhhhhyyyoooyyyaaaaaghhhhyyyooo#..",
        "..#ggggggggnjqmmmmmqjnggggggggggg#.. ....#bgggggggggb#..#bgggggggggb#.... ..#yhhyyyoooooooyyyaaaghhyyyoooo#...",
        "..#ggcccccccnjqqqqqjnccccccccccgg#.. ....#bcccccccccb#..#bcccccccccb#.... ..#yyyyoooo###oooooyyaayyyoooo##....",
        "..#bggggggggnjqqqqqjngggggggggggb#.. ....#bbbbbbbbbbb#..#bbbbbbbbbbb#.... ..#yyoooo##...##oooooyyyoooo##......",
        "...#bbbbbbbbnnjjqjjnnbbbbbbbbbbb#... .....#bbbbbbbbb#....#bbbbbbbbb#..... ..#oooo##.......###ooooooo##........",
        "....#########nnnjnnn############.... ......#########......#########...... ..#oo##............##ooo##..........",
        ".............###n###................ .................................... ...##................###............",
        "................#................... .................................... ....................................",
        ".................................... .................................... ....................................",
        // Pack     |     Craft     |     Journal
        ".................................... .................................... ....................................",
        "...........##############........... .................#.................. ....................................",
        "..........#ghhhhhhhhhhhhg#.......... ................#w##................ .......#######################......",
        ".........#gggggggggggggggg#......... ..............##wiww#............... ......#ohhhhhhhhhhhhhhhhhhhhhg#.....",
        ".........#ggccccccccccccgg#......... .......#.....#iwiiiiw#.............. .....#oggggggggggggggggggghgggg#....",
        ".........#gggg########gggg#......... ......#h#...#iiiiiiiiw##............ .....#ogrrooddddddddddddddhdggg#....",
        ".....#####ggg##########ggg#####..... ......#h#...#uiiiiiiiiww#........... .....#ogrrooddddddddddddhhwhhgg#....",
        "....#ghhhhhhhhhhhhhhhhhhhhhhhhg#.... ....##hhh##..#lliiiiiiiiw#....#..... ...###ogrrooddddddddddddddhddgg#....",
        "...#gghhhhhhhhhhhhhhhhhhhhhhhhgg#... ...#hhhwhhh#.#lllliiiiiiii#..#w#.... ..#ghhhhhgooddddddddddddddhddgg#....",
        "...#gggggggggggggggaaaaaaaaaaaag#... ....##hhh##...#lllliiiiiiuu###w##... ..#gggggggbodddyyyyyyyyyyddddgg#....",
        "...#ghaaaaaaaaaaaaaaaaaaaaaaaaag#... ......#h#.....#chllliiiiiu##wwwww#.. ..#bbbbbbbbodddyyyyyyyyyyddddgg#....",
        "...#ghaaaaaaaaaaaaaaaaaaaaaaaaag#... ......#h#....#chcclllliiuu#.##w##... ...#bbbbbboodddddddddddddddddgg#....",
        "...#gghaaaaaaaryyyyyyraaaaaaaaag#... .......#....#chcccrlllluu#...#w#.... ....##ogrroodddddddddddddddddgg#....",
        "...#gghhaaaaaryyjjjjyyraaaaaaagg#... ...........#chcccrr#ullmu#....#..... .....#ogrroodddgggggggdddddddgg#....",
        "...#gggahhhharyjssmmjyraaaaaaccg#... ..........#chcccrr#.#qmmmq#......... ...###ogrroodddddddddddddddddgg#....",
        "...#gggaaaaahryjmmmmjyraaccccagg#... ...#######chcccrr####mmmmm#######... ..#ghhhhhgoodddddddddddddddddgg#....",
        "...#dgggggaaaryjmmmmjyrccaaggggd#... ..#sssssssssssssssssqqmmmqqssssss#.. ..#gggggggbodddggggggggddddddgg#....",
        "..#cdddddddddryyjjjjyyrdddddddddc#.. .#issssssssssssssssssqqmqqsssssss#.. ..#bbbbbbbbodddddddddddddddddgg#....",
        ".#yyyddddddddrryyyyyyrrddddddddyyy#. ..#iiiiiiiiiiiiiiiiiiqqqqqiiiiii#... ...#bbbbbboodddddddddddddddddgg#....",
        ".#yyyyybooooorrrrrrrrrrooooobyyyyy#. ...##iiiiiiiiiiiiiiiiiiqiiiiiii#.... ....##ogrroodddddddddddddddddgg#....",
        ".#cccccboooooorrrrrrrroooooobccccc#. ....#tttimmmmmmmmmmmmmmmmmmmmmm#.... .....#ogrrooddddddddfmmmmeeedgg#....",
        ".#cccccboccccccccccccccccccobccccc#. .....#tttttttllllllttttttttttt#..... ...###ogrrooddddddddfmmmmeeedgg#....",
        ".#cccccbchhhhhhhhhhhhhhhhggcbccccc#. ......#ttttttiillllttttttttttt#..... ..#ghhhhhgooddddddddfmmmmeeedgg#....",
        ".#cccccbcggggggggggggggggggcbccccc#. .......###tttiillllttttttttt##...... ..#gggggggboddddddddfmmmmeeedgg#....",
        ".#cccccbcccccccccccccggcccccbccccc#. ..........###iillllttttt####........ ..#bbbbbbbboddddddddfmmmmeeeggg#....",
        ".#cccccbccccbbbbbbbbbggbccccbccccc#. ............#iilllltttt#............ ...#bbbbbbooggggggggfmmmmeeeggg#....",
        ".#cccccbccccbbbbbbbbbggbccccbccccc#. ............#iilllltttt#............ ....##ooggggggggggggfmmmmeeeggo#....",
        ".#rcccrbccccccccccccccccccccbrcccr#. .......#####tlllllltttt######....... .....#oooooooooooooofmmmmeeeooo#....",
        "..#rrrrbrccccccccccccccccccrbrrrr#.. ......#hhhhhhhhhhhhhhhhhhhhhg#...... .....#rooooooooooooofmmmmeeeooy#....",
        "...#rrrbrrrrrrrrrrrrrrrrrrrrbrrr#... .....#oggggggggggggggggggggggo#..... .....#ryhhccccccccccfmmmmeeehyy#....",
        "...#rrrrbrrrrrrrrrrrrrrrrrrbrrrr#... .....#oooooooooooooooooooooooo#..... .....#ryhhhhhhhhhhhhfmmmeeeehyy#....",
        "....#rrrrrrrrrrrrrrrrrrrrrrrrrr#.... .....#oooooooooooooooooooooooo#..... .....#rryyyyyyyyyyyymmmeyeeeyyr#....",
        ".....##########################..... ......#oooooooooooooooooooooo#...... ......#rrrrrrrrrrrrrmeerrreerr#.....",
        ".................................... .......######################....... .......#############e######e##......",
        ".................................... .................................... ....................#......#........",
        ".................................... .................................... ...................................."
    )

    // This sword is used only when armed without a Kit weapon.
    private val sword=arrayOf(
        "....................................",
        "....................................",
        "............................#####...",
        ".........................####hhh##..",
        ".......................###swhhhgc#..",
        "......................##wswhhhgcc#..",
        ".....................##wswhhhgcca#..",
        "....................##wswhhhgcca##..",
        "...................##wswhhhgccay#...",
        "..................##wswhhhgccayg#...",
        ".................##wswhhhgccayg##...",
        "................##wswhhhgccaygo#....",
        "...#####.......##wswhhhgccaygo##....",
        "...#ygg##.....##wswhhhgccaygo##.....",
        "...#ghha###..##wswhhhgccaygo##......",
        "...##ghhac#.##wswhhhgccaygo##.......",
        "....##ggaa###wswhhhgccaygo##........",
        ".....#coohw#wswhhhgccaygo##.........",
        ".....#bcaghwswhhhgccaygo##..........",
        ".....##bcayhhyhhgccaygo##...........",
        "......##bggmmgagccaygo##............",
        ".......#hgsffmbccaygo##.............",
        ".......#hgfmmeowaygo##..............",
        ".......#ygmeejohwgo##...............",
        "......##goeejoaghw####..............",
        ".....##wmgobobcaghagc#..............",
        "....##gmqeood#bcagayg#..............",
        "...##wggejjd###bcghga#..............",
        "..##yaqgojd##.##bggob#..............",
        ".##yhhcjod##...##bc###..............",
        ".#yhmggod##.....####................",
        ".#cgeeod##..........................",
        ".##obr###...........................",
        "..#####.............................",
        "....................................",
        "...................................."
    )

    // The Arsenal icons have a dark outline. A single warm pixel just
    // outside it separates the silhouette from Use in its resting state.
    // The pack, the avatar and every original opaque pixel stay untouched.
    fun backlit(badge:IntArray):IntArray {
        require(badge.size==32*32)
        val out=badge.copyOf()
        for(i in badge.indices) if(badge[i]==0) {
            val x=i%32
            if((x<31 && badge[i+1]!=0) || (i<32*31 && badge[i+32]!=0)) {
                out[i]=0xffffeabf.toInt()
            } else if((x>0 && badge[i-1]!=0) || (i>=32 && badge[i-32]!=0)) {
                out[i]=0xffeb9c57.toInt()
            }
        }
        return out
    }

    // Attack is the sweep behind the equipped item's own badge.
    // Never replace equipment or a captured Hunt skill with a generic sword.
    fun pixels(label:String):IntArray? {
        val n=when(label) {
            "Hook" -> 0
            "Guard" -> 1
            "Ward" -> 2
            "Interact" -> 3
            "Jump" -> 4
            "Mount" -> 5
            "Use" -> 6
            "Attack" -> 7
            "Smart Cursor" -> 8
            "Aim mode" -> 9
            "Target lock" -> 10
            "Auto select" -> 11
            "Cycle profile" -> 12
            "Pause" -> 13
            "Survey" -> 14
            "Pack" -> 15
            "Craft" -> 16
            "Journal" -> 17
            "Sword" -> 18
            else -> return null
        }
        val x=n%3*(SIZE+1)
        val y=n/3*SIZE
        val output=IntArray(SIZE*SIZE)
        for(row in 0 until SIZE) {
            val strip=if(n==18) sword[row] else rows[y+row]
            for(col in 0 until SIZE) output[row*SIZE+col]=palette[strip[x+col].code]
        }
        return output
    }
}
