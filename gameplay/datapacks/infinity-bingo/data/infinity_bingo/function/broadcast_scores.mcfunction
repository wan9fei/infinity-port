# 广播所有在线玩家的积分
tellraw @a [{"text":"—— 比分 ——","color":"dark_gray"}]
execute as @a run tellraw @a [{"text":"  ● ","color":"gold"},{"selector":"@s"},{"text":" ","color":"gray"},{"score":{"name":"@s","objective":"infinity_points"}},{"text":" 分","color":"white"}]
