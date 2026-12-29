"""Generate YAMB templates and mirror the three resource layouts. No external pack data is bundled."""
import json
from itertools import combinations
from pathlib import Path
from prepare_bingo_bac import goal_path
from zipfile import ZipFile, ZIP_DEFLATED, ZipInfo

root=Path(__file__).resolve().parents[1]
res=root / 'src/main/resources'
pack=root / 'datapacks/infinity-bingo'
path=Path('data/infinity_bingo/yet-another-minecraft-bingo')
tier=path/'tierlists'
obj=path/'objectives'
ns='infinity_bingo:'
def load(f):
    return json.loads((res/f).read_text('utf8'))

def write(file,data,indent=4):
    content=json.dumps(data,ensure_ascii=False,indent=indent)+'\n'
    for folder in (res,pack):
        (folder/file).write_text(content,encoding='utf8',newline='\n')

def table(name,**tiers):
    write(tier/(name+'.tierlist.json'),{'replace':False,'values':[],**{k:tiers.get(k,[])for k in 'SABCD'}})

def objective(key,data):
    write(obj/(key+'.json'), data)
    return ns+key

def group(key,text,items):
    return objective(key,{'type':'all_of','display':{'item':items[0],'name':{'text':text},
        'lore':[{'text':f'集齐列出的 {len(items)} 种物品'}]},'objectives':items})

# The 1,304-item family catalogue already omits copper blocks except the torch.
# Keep that item for composite objectives, but never draw it as a standalone D.
single_items=[item for item in load('infinity/item_families.json')['pool'] if item!='minecraft:copper_torch']
write(tier/'infinity_all_items.tierlist.json',
      {'replace':False,'values':[],'S':[],'A':[],'B':[],'C':[],'D':single_items,'groups':[]},indent=2)

base=load(tier/'infinity_extra_goals.tierlist.json')
catalogue=load('infinity/bingo_bac_goals.json')
goals=catalogue['goals']
labels={'blazeandcave':'BlazeandCave’s Advancements Pack','minecraft':'原版进度','structure':'结构探索'}
by_source={}
bac=[]
for goal in goals:
    name=goal_path(goal['id'])
    by_source[goal['id']]=ns+'bac_'+name.replace('/','_')
    label=labels[goal['id'].split(':')[0]]
    bac.append(objective('bac_'+name.replace('/','_'),{'type':'advancement',
        'advancement':ns+'bac/'+name,'display':{'item':goal['icon'],'name':{'text':goal['name']},
        'lore':[{'text':line} for line in goal.get('details', [])] + [{'text':'队内共享 · 本局完成'},{'text':label}]}}))
if not bac or len(bac)!=len(set(bac)):
    raise ValueError("BAC tasks must have unique, nonempty objective IDs")
# Remove only the obsolete generated BAC wrappers. Unrelated hand-written tasks are preserved.
wanted={x.split(':',1)[1]+'.json' for x in bac}
for folder in (res,pack):
    directory=(folder/obj).resolve()
    for stale in directory.glob('bac_*.json'):
        if stale.name in wanted or stale.is_symlink() or stale.resolve().parent!=directory:
            continue
        definition=json.loads(stale.read_text('utf8'))
        if definition.get('type')=='advancement' and definition.get('advancement','').startswith(ns+'bac/'):
            stale.unlink()
tiers={k:base[k] for k in 'SAB'}
# Each pair is symmetric. A group of more than two would also exclude unrelated
# ordinary kills (e.g. spider and skeleton) whenever one of them was selected.
kills=base['C']
if len(set(kills))!=len(kills) or not all(k.startswith(ns+'kill_') for k in kills):
    raise ValueError("Unexpected legacy kill table")
groups=[]
for goal in goals:
    for mob in goal.get('killConflicts',[]):
        key=ns+'kill_'+mob
        if key not in kills: raise ValueError("Unknown mob objective "+key)
        groups.append([by_source[goal['id']],key])
# Special kills can also share a victim with another special objective.
for a,b in combinations(goals,2):
    if set(a.get('killConflicts',())).intersection(b.get('killConflicts',())):
        groups.append([by_source[a['id']],by_source[b['id']]])
for pair in catalogue.get('overlaps',[]):
    groups.append([by_source[x] for x in pair])
# The YAMB group picker divides weight once per group membership. Keep pairs
# out of its weight calculation and exclude only after a tile has been picked.
(res/'infinity/bingo_progress_conflicts.json').write_text(
    json.dumps({'pairs':groups},ensure_ascii=False,indent=2)+'\n',encoding='utf8',newline='\n')
table('infinity_relay_goals',**tiers,C=bac+kills)

# Standalone worlds with no optional BAC pack should never get an unwinnable, unregistered goal.
vanilla='''story/deflect_arrow story/enchant_item
adventure/kill_a_mob adventure/shoot_arrow adventure/trade
adventure/two_birds_one_arrow adventure/whos_the_pillager_now
husbandry/breed_an_animal husbandry/tame_an_animal husbandry/fishy_business
husbandry/silk_touch_nest nether/brew_potion'''.split()
table('infinity_base_goals',**tiers,C=['minecraft:'+x for x in vanilla])

# S, A and B can each occupy all 25 slots. Keep the small default banks unchanged for ordinary games.
more=[]
# YAMB de-duplicates on children before the template is expanded. Give each its own safe placeholder.
placeholders=iter("wheat carrot potato apple bread melon_slice beetroot bamboo cactus kelp dandelion snowball bone arrow string leather egg charcoal".split())
for i in range(2):
    for key in base['A']:
        name=key.split(':')[1]
        template=load(obj/(name+'.json'))
        template['objectives']=['minecraft:'+next(placeholders)]
        more.append(objective(name+'_extra'+str(i), template))
table('infinity_more_random', A=more)
# Additional copper sets have disjoint members so a 100% copper board stays copper.
pairs=[
    ('铜制采掘工具','copper_axe copper_pickaxe'), ('铜制农具','copper_shovel copper_hoe'),
    ('铜制武器','copper_spear copper_sword'), ('铜护腿与靴子','copper_leggings copper_boots'),
    ('铜头盔与胸甲','copper_helmet copper_chestplate'), ('铜制坐骑盔甲','copper_horse_armor copper_nautilus_armor'),
    ('粗铜与粗铜块','raw_copper raw_copper_block'), ('铜锭与铜粒','copper_ingot copper_nugget'),
    ('铜火把、火把与灵魂火把','copper_torch torch soul_torch'), ('两种铜矿石','copper_ore deepslate_copper_ore')
]
more=[group(f'copper_pair_{i//2}_{i%2}', '集齐'+label, ['minecraft:'+m for m in members.split()])
      for i,(label,members) in enumerate(pairs)]
table('infinity_more_copper',S=more)
colors='white orange magenta light_blue yellow lime pink gray light_gray cyan purple blue brown green red black'.split()
more=[]
for color,label in zip(colors,'白 橙 品红 淡蓝 黄 黄绿 粉红 灰 淡灰 青 紫 蓝 棕 绿 红 黑'.split()):
    ids=['minecraft:'+color+'_'+item for item in ('wool','carpet','bed','banner')]
    more.append(group('textile_'+color,f'集齐{label}色纺织品',ids))
table('infinity_more_fixed',B=more)
with ZipFile(pack.with_suffix('.zip'),'w') as out:
    for f in sorted(pack.rglob('*')):
        if f.is_file():
            out.writestr(ZipInfo(f.relative_to(pack).as_posix()),f.read_bytes(),compress_type=ZIP_DEFLATED)
