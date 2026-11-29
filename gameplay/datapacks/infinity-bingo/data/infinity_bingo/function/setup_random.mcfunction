# 随机维度 Bingo——手动执行：/function infinity_bingo:setup_random
# 依赖玩法1（infinity 的每 N 分钟换维度循环）；本包只保证目标判定与记分板。
scoreboard objectives add infinity_points dummy {"text":"∞ Bingo 积分"}
scoreboard objectives add infinity_bingo dummy {"text":"∞ Bingo 内部状态"}
scoreboard objectives add infinity_bingo_target dummy {"text":"∞ Bingo 胜利阈值"}
execute unless score #target infinity_bingo_target = #target infinity_bingo_target run scoreboard players set #target infinity_bingo_target 0
scoreboard players set #state infinity_bingo 0
tellraw @a [{"text":"[∞ Bingo] ","color":"gold","bold":true},{"text":"随机维度 Bingo","color":"yellow"}]
tellraw @a [{"text":"  0. ","color":"gray"},{"text":"服务端加 -Dinfinity.palette=all","color":"white"},{"text":"（26.3 全方块调色板）后重启","color":"dark_gray"}]
tellraw @a [{"text":"  1. ","color":"gray"},{"text":"/bingo shuffleteams 1","color":"white"},{"text":"   + ","color":"gray"},{"text":"/bingo goal items 10","color":"white"}]
tellraw @a [{"text":"  2. ","color":"gray"},{"text":"/bingo filter +infinity_all_blocks -unobtainable -tedious","color":"white"},{"text":"   （palette=all 时全方块都可用）","color":"dark_gray"}]
tellraw @a [{"text":"  3. ","color":"gray"},{"text":"/function infinity_bingo:setup_skygrid","color":"white"},{"text":" 的 4~6 步同样适用，只是不要 goto skygrid","color":"dark_gray"}]
tellraw @a [{"text":"  4. ","color":"gray"},{"text":"/bingo start","color":"white"},{"text":"   ；换维度由玩法1 循环负责，Bingo 不会传送玩家（SMP 模式）","color":"dark_gray"}]
tellraw @a [{"text":"  注意：","color":"gray"},{"text":"不要使用 /bingo lobby","color":"red"},{"text":"（会删除世界）。","color":"gray"}]
