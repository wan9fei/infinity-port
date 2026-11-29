tellraw @s [{"text":"[审核] 书 → 门","bold":true,"color":"gold"}]
tellraw @s [{"text":"正在主世界测试点（0,74,0 附近）搭建石台与下界门，并把你传送到门前。","color":"white"}]
execute in minecraft:overworld run fill 0 73 0 2 73 2 minecraft:stone
execute in minecraft:overworld run fill 0 73 3 2 73 3 minecraft:obsidian
execute in minecraft:overworld run fill 0 76 3 2 76 3 minecraft:obsidian
execute in minecraft:overworld run fill 0 74 3 0 75 3 minecraft:obsidian
execute in minecraft:overworld run fill 2 74 3 2 75 3 minecraft:obsidian
execute in minecraft:overworld run fill 1 74 3 1 75 3 minecraft:nether_portal[axis=x]
execute in minecraft:overworld run tp @s 1.5 74 1.5 0 0
give @s minecraft:written_book[minecraft:written_book_content={title:"Review Book",author:"infinity",pages:["the hollow mountain"]}] 1
tellraw @s [{"text":"已给一本内容为 the hollow mountain 的书。把它丢进传送门：门应变成彩色（#8EEEE6 附近）的 infinity:neither_portal；走进去应到达 infinity:dim_1603202742。再试自己写的书：不同文本应到不同维度，同一文本应稳定到同一维度。","color":"white"}]