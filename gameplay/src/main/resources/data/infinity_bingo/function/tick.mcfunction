# 每 tick 调用（成本极低：仅在游戏中累加计数器）
execute if score #state infinity_bingo matches 2 run scoreboard players add #timer infinity_bingo 1
execute if score #timer infinity_bingo matches 20.. run function infinity_bingo:check
