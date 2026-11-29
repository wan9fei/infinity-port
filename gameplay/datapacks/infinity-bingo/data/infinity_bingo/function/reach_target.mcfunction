# 首次达到阈值：每人每局只播报一次
execute if score #reached infinity_bingo matches 1 run return 0
scoreboard players set #reached infinity_bingo 1
tellraw @a [{"text":"[∞ Bingo] ","color":"gold","bold":true},{"selector":"@s"},{"text":" 达到胜利阈值 ","color":"yellow"},{"score":{"name":"@s","objective":"infinity_points"}},{"text":" 分！","color":"yellow"}]
tellraw @a [{"text":"  管理员可执行 /bingo end 结束本局（本数据包不会自动调用 Bingo 命令）。","color":"gray"}]
