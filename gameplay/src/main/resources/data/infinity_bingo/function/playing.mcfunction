# ∞ Bingo · 进入游戏中（on_playing）——复位本局计数器
scoreboard players set #state infinity_bingo 2
scoreboard players set #timer infinity_bingo 0
scoreboard players set #reached infinity_bingo 0
scoreboard players reset * infinity_points
# 把「抵达 skygrid」重置回未完成，使本局可以重新判定（玩家若已在内部，20 tick 内会自动再授予）
advancement revoke @a only infinity_bingo:visit_skygrid
execute if score #target infinity_bingo_target matches 1.. run tellraw @a [{"text":"积分目标 · ","color":"gold"},{"score":{"name":"#target","objective":"infinity_bingo_target"}},{"text":" 分","color":"gray"}]
