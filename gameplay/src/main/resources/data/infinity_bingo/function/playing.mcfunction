# ∞ Bingo · 进入游戏中（on_playing）——复位本局计数器
scoreboard players set #state infinity_bingo 2
scoreboard players set #timer infinity_bingo 0
scoreboard players set #reached infinity_bingo 0
scoreboard players reset * infinity_points
# 把「抵达 skygrid」重置回未完成，使本局可以重新判定（玩家若已在内部，20 tick 内会自动再授予）
advancement revoke @a only infinity_bingo:visit_skygrid
tellraw @a [{"text":"[∞ Bingo] ","color":"gold","bold":true},{"text":"开始！","color":"yellow"},{"text":" 挖掘/合成/击杀按原版统计、方块按背包、积分按 infinity_points 记分板判定。","color":"gray"}]
tellraw @a [{"text":"  阈值检测：","color":"gray"},{"text":"每 20 tick 检查一次","color":"white"},{"text":"（#target infinity_bingo_target，0 = 关闭）。","color":"gray"}]
