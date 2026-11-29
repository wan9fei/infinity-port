# ∞ Bingo · 倒计时开始（on_starting）
scoreboard players set #state infinity_bingo 1
scoreboard players set #timer infinity_bingo 0
scoreboard players set #reached infinity_bingo 0
scoreboard players reset * infinity_points
tellraw @a [{"text":"[∞ Bingo] ","color":"gold","bold":true},{"text":"开局准备中…","color":"yellow"}]
