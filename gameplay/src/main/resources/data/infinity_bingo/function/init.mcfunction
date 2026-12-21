# ∞ Bingo · 开局前（on_pregame）——幂等：只补记分板、复位状态
scoreboard objectives add infinity_points dummy {"text":"∞ Bingo 积分"}
scoreboard objectives add infinity_bingo dummy {"text":"∞ Bingo 内部状态"}
scoreboard objectives add infinity_bingo_target dummy {"text":"∞ Bingo 胜利阈值"}
scoreboard players set #state infinity_bingo 0
scoreboard players set #timer infinity_bingo 0
scoreboard players set #reached infinity_bingo 0
# 阈值未设置时补 0（0 = 关闭阈值检测）；已设置则保留
execute unless score #target infinity_bingo_target = #target infinity_bingo_target run scoreboard players set #target infinity_bingo_target 0
scoreboard players reset * infinity_points
