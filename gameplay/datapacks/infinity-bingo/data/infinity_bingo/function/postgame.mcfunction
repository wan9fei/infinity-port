# ∞ Bingo · 结束（on_postgame）——计算并广播胜者
scoreboard players set #state infinity_bingo 3
scoreboard players set #best infinity_bingo 0
execute as @a if score @s infinity_points > #best infinity_bingo run scoreboard players operation #best infinity_bingo = @s infinity_points
tellraw @a [{"text":"[∞ Bingo] ","color":"gold","bold":true},{"text":"本局结束。","color":"yellow"}]
execute if score #best infinity_bingo matches 1.. run tellraw @a [{"text":"  🏆 胜者：","color":"gold"}]
execute as @a if score @s infinity_points = #best infinity_bingo if score #best infinity_bingo matches 1.. run tellraw @a [{"text":"     ","color":"gray"},{"selector":"@s"},{"text":" — ","color":"dark_gray"},{"score":{"name":"@s","objective":"infinity_points"}},{"text":" 分","color":"white"}]
execute if score #best infinity_bingo matches ..0 run tellraw @a [{"text":"  本局无人得分。","color":"gray"}]
function infinity_bingo:broadcast_scores
