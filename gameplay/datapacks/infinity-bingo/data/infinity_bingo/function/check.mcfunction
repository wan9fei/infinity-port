# 每 20 tick：检查是否有人达到胜利阈值（#target infinity_bingo_target，0 = 关闭）
scoreboard players set #timer infinity_bingo 0
execute unless score #target infinity_bingo_target matches 1.. run return 0
execute as @a if score @s infinity_points >= #target infinity_bingo_target run function infinity_bingo:reach_target
