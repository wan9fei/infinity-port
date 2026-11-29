tellraw @s [{"text":"[审核] 随机维度（未硬编码的世界）","bold":true,"color":"gold"}]
tellraw @s [{"text":"做法：先 /function infinity:review/portal 搭好传送门；把成书或书与笔丢进门——文本不同 → 维度不同，文本相同 → 永远同一维度。也可用 /infinity goto <id> 直接跳。","color":"white"}]
give @s minecraft:written_book[minecraft:written_book_content={title:"Review Random A",author:"infinity",pages:["hello infinity"]}] 1
give @s minecraft:written_book[minecraft:written_book_content={title:"Review Random B",author:"infinity",pages:["abc"]}] 1
tellraw @s [{"text":"审核点：① 同文本是否稳定同维度；② 地形是否有起伏/洞穴/海洋，而不是单一方块 + 随机形状；③ 群系是否成片、不同群系地表材料是否不同；④ 海平面/地面方块/液体是否与 /infinity info <id> 显示的一致（液体有 1/5 概率本身是固体方块）；⑤ 雾/日月/明暗/染色是否逐维不同。当前 M2a 近似下 ②③ 不合格，M9 正在按原版噪声地形 + 气候群系重做。","color":"white"}]
