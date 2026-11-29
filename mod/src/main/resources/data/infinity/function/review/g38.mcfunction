infinity goto 1537997313
tellraw @s [{"text":"[审核] G38 decay","bold":true,"color":"gold"}]
tellraw @s [{"text":"预期：主世界地形，离原点越远越破碎：每区块按 k=chunkX²+chunkZ² 随机交换方块，半径随距离增大，水也一起被交换。\n审核点：近处完整、远处成片错位、水是否受影响；高坐标不会崩（本移植修了 int 溢出，原版会崩）；地形同 G30（M9 修）。","color":"white"}]
