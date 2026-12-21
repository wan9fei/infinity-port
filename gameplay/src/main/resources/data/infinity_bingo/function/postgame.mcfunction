# ∞ Bingo · 结束后只报告非零的扩展积分。Bingo 自行显示胜负。
scoreboard players set #state infinity_bingo 3
scoreboard players set #best infinity_bingo 0
# execute as forks before assignment. Reduce all sources with the scoreboard maximum operator.
execute if entity @a run scoreboard players operation #best infinity_bingo > @a infinity_points
execute as @a if score @s infinity_points = #best infinity_bingo if score #best infinity_bingo matches 1.. run tellraw @a [{"text":"积分最高 · ","color":"gold"},{"selector":"@s"},{"text":"  "},{"score":{"name":"@s","objective":"infinity_points"}},{"text":" 分","color":"gray"}]
