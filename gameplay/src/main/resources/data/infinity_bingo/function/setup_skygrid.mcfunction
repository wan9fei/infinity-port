# 单维度 Bingo（skygrid）——手动执行：/function infinity_bingo:setup_skygrid
# 只做记分板与说明；传送与 /bingo start 由玩家/管理员手动执行。
scoreboard objectives add infinity_points dummy {"text":"∞ Bingo 积分"}
scoreboard objectives add infinity_bingo dummy {"text":"∞ Bingo 内部状态"}
scoreboard objectives add infinity_bingo_target dummy {"text":"∞ Bingo 胜利阈值"}
execute unless score #target infinity_bingo_target = #target infinity_bingo_target run scoreboard players set #target infinity_bingo_target 0
scoreboard players set #state infinity_bingo 0
tellraw @a [{"text":"[∞ Bingo] ","color":"gold","bold":true},{"text":"Skygrid 单维度 Bingo","color":"yellow"}]
tellraw @a [{"text":"  1. ","color":"gray"},{"text":"/infinity goto skygrid","color":"white"},{"text":"   （= infinity:dim_927632079，空中方块网格）","color":"dark_gray"}]
tellraw @a [{"text":"  2. ","color":"gray"},{"text":"/bingo shuffleteams 1","color":"white"},{"text":"   （单人/合作；多人请填队伍数）","color":"dark_gray"}]
tellraw @a [{"text":"  3. ","color":"gray"},{"text":"/bingo goal items 10","color":"white"},{"text":"   + ","color":"gray"},{"text":"/bingo timelimit off","color":"white"}]
tellraw @a [{"text":"  4. ","color":"gray"},{"text":"/bingo filter +infinity_all_blocks -unobtainable -tedious","color":"white"}]
tellraw @a [{"text":"  5. ","color":"gray"},{"text":"/bingo difficulty 1 3 5 8 8","color":"white"},{"text":"   （S/A/B/C/D 各档数量）","color":"dark_gray"}]
tellraw @a [{"text":"  6. ","color":"gray"},{"text":"/bingo start","color":"white"},{"text":"   （本包只会初始化记分板，不会替你开局）","color":"dark_gray"}]
tellraw @a [{"text":"  提示：skygrid 没有地面，先给自己一块落脚平台；","color":"gray"},{"text":"/bingo options spawn_distance 1","color":"white"}]
