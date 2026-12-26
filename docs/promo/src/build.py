import sys; sys.path[:0]=['/tmp/promo/lib','/tmp/promo/dawnmine']
from render import *; from brand import BRAND
R='/home/user/dawnmine/docs/promo/capture/raw/'
F=lambda *a,**k: feature_card(BRAND,*a,**k)
HERO=R+'dm_05_upper_b.png'
BIG=" .bt{font-size:46px} .bd{font-size:32px;margin-top:14px}"
def boxes(items,cols=2,rows=2):
    b="".join(f'<div class="box"><div class="bt">{a}</div><div class="bd">{c}</div></div>' for a,c in items)
    return f'<div class="grid" style="grid-template-columns:repeat({cols},1fr);grid-template-rows:repeat({rows},1fr)">{b}</div>'

reset=info_card(BRAND,"Every morning at dawn","A new mine, every day",
  boxes([("Daily reset","06:00 by default. Hour, minute and time zone are config values."),
         ("Warnings first","Players inside get warnings 15, 5 and 1 minute before, then entry locks."),
         ("Nobody loses gear","Everyone is moved to the surface with their full inventory before the old mine is cleared."),
         ("One new run","The next mine is fully built before entry opens. After downtime it catches up with exactly one reset.")]),BIG)
owners=info_card(BRAND,"For server owners","Built to run unattended",
  boxes([("Server side only","Players join with a normal client. Nothing to install on their side."),
         ("Touches nothing else","Everything lives in the dawnmine:mine dimension. The overworld and other dimensions are never edited."),
         ("Pre-generated","The whole mine is built before players enter, so nothing generates while they explore."),
         ("Your pack's ores","An ore catalog in config maps your pack's ores to each layer, with its own rarity per depth.")]),BIG)

fair=info_card(BRAND,"Fair play, enforced","Mine, don't grief",
  boxes([("Only the ores break","Walls, floors and structures can't be broken. Players get a clear message when they try."),
         ("Torches and ladders only","Ordinary and soul torches and ladders can be placed. Nothing else."),
         ("No PvP in the mine","Players can't hurt each other anywhere inside the dimension."),
         ("You keep your gear","Leaving with /dawnmine leave or being evacuated at reset always keeps your inventory.")]),BIG)

cards=[
 ('01-title',title_card(BRAND,HERO)),
 ('02-teleporter',F(R+'dm_02_teleporter_a.png',"Enter from a lodestone","Staff bind one overworld lodestone with a single command. Players right-click it and arrive in the mine.",zoom=1.4,focus="50% 30%")),
 ('03-upper',F(R+'dm_05_upper_a.png',"One mine for the whole server","Every player explores the same mine on the same day. Meet, race and team up underground.")),
 ('04-middle',F(R+'dm_06_middle_b.png',"Deeper means richer","Below the Upper Galleries, the Middle Descent turns to deepslate, with redstone, gold and gem ores in the walls.")),
 ('05-chaos',F(R+'dm_07_chaos_b.png',"Chaos Depths","Blackstone halls with quartz and the rarest modded ores. This is where teams come to push.")),
 ('06-nether',F(R+'dm_08_nether_layer_a.png',"A nether layer at the bottom","The fourth and deepest layer swaps stone for netherrack and basalt.")),
 ('07-descent',F(R+'dm_09_descent_a.png',"Descend layer by layer","Each layer connects to the next through a main descent. How far you go is your call.",zoom=1.2,focus="55% 55%")),
 ('08-ores',F(R+'dm_11_ores_close_a.png',"36 ore types from your pack","Built against the Rustic Craft 2 pack: every ore it ships, vanilla and modded, is placed by depth and rarity.")),
 ('09-mobs',F(R+'dm_12_mobs_a.png',"Mobs level up with depth","Leveled nametags show the threat at a glance. Deeper mobs get up to double health, double damage and 40% more speed.",zoom=2.0,focus="0% 45%")),
 ('10-loot',F(R+'dm_13_loot_a.png',"Guarded vaults","Gold-trimmed vault chests sit behind higher-level guards. Ordinary crates and barrels are scattered along the routes.",zoom=1.5,focus="80% 60%")),
 ('11-mineshaft',F(R+'dm_10_mineshaft_a.png',"Mineshafts and timber","Rail tunnels, timber supports and foreman's offices break up the caves.")),
 ('12-protect',fair),
 ('13-reset',reset),
 ('14-setup',F(R+'dm_01_setup_guide_a.png',"Guided setup","/dawnmine setup guide marks each step done, next or todo and names the exact command to run.",zoom=1.6,focus="0% 85%")),
 ('15-owners',owners),
]
O2='/tmp/promo/dawnmine/gallery/'
import shutil; shutil.rmtree(O2,ignore_errors=True)
J=[(*c,O2+f'gallery-{k}.png') for k,c in cards]
B2=dict(BRAND,tagline='One shared mine for the whole server, rebuilt every dawn.',chips=["NeoForge 1.21.1","Forge 1.20.1","Server side"])
J.append((*header_banner(B2,HERO),O2+'banner.png'))
render_all(J)
