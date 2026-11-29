# ∞ Bingo · 开局前（on_pregame）——幂等：只补记分板、复位状态、播报规则
scoreboard objectives add infinity_points dummy {"text":"∞ Bingo 积分"}
scoreboard objectives add infinity_bingo dummy {"text":"∞ Bingo 内部状态"}
scoreboard objectives add infinity_bingo_target dummy {"text":"∞ Bingo 胜利阈值"}
scoreboard players set #state infinity_bingo 0
scoreboard players set #timer infinity_bingo 0
scoreboard players set #reached infinity_bingo 0
# 阈值未设置时补 0（0 = 关闭阈值检测）；已设置则保留
execute unless score #target infinity_bingo_target = #target infinity_bingo_target run scoreboard players set #target infinity_bingo_target 0
scoreboard players reset * infinity_points
tellraw @a [{"text":"[∞ Bingo] ","color":"gold","bold":true},{"text":"20w14∞ 全方块扩展已载入。","color":"yellow"}]
tellraw @a [{"text":"  方块目标池：","color":"gray"},{"text":"+infinity_all_blocks","color":"white"},{"text":"（719 个可获得方块物品）","color":"gray"}]
tellraw @a [{"text":"  随机维度用：","color":"gray"},{"text":"+infinity_random_palette","color":"white"},{"text":"（默认 1.16 调色板会生成的方块）","color":"gray"}]
tellraw @a [{"text":"  胜利阈值：","color":"gray"},{"text":"0","color":"white"},{"text":" = 关闭（","color":"gray"},{"text":"/scoreboard players set #target infinity_bingo_target 10","color":"white"},{"text":"）","color":"gray"}]
tellraw @a [{"text":"  自定义目标：","color":"gray"},{"text":"/bingo card 1 set infinity_bingo:mine_any_64","color":"white"},{"text":" 等 8 个 infinity_bingo:* 目标","color":"gray"}]
