give @s infinity:book_box 8
give @s infinity:cursor 8
give @s infinity:ant 8
give @s infinity:zone 8
give @s infinity:netherite_stairs 16
give @s infinity:fine_item 1
give @s infinity:footprint 2
tellraw @s [{"text":"[审核] 内容物品","bold":true,"color":"gold"}]
tellraw @s [{"text":"book_box：放下后右键，应掉出一本标题为 区块X/区块Z/朝向/距离/Y 的成书；\n同一方块重复右键应得到同一本书。\n ant/zone：放置后看是否按 Langton 蚂蚁移动 / 结界的中毒+失明。\n cursor：应每秒在绿黑之间闪烁；放置/破坏是石头音。\n netherite_stairs：应可正常行走、不可合成。\n fine_item / footprint：仅装饰，无合成。","color":"white"}]