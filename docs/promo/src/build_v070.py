import sys; sys.path[:0]=['/tmp/promo/lib','/tmp/promo/dawnmine']
from render import *; from brand import BRAND
H='/mnt/project-files/promo/dawnmine/hub/'; V='/tmp/promo/dawnmine/v070/'
F=lambda *a,**k: feature_card(BRAND,*a,**k)
cards=[
 ('16-hub',F(H+'01-arrival.png',"A mining camp at the entrance","The hub is a timbered cavern. Players arrive facing the Mine Gate, with signs to the mine, the Surface Lift and the Foreman's Dispatch.",focus="50% 40%")),
 ('17-hub-overview',F(H+'02-overview.png',"The hub from above","Rock walls, spruce frames, roof trusses and hanging lanterns around a central arrival pad.",focus="50% 50%")),
 ('18-mine-gate',F(H+'03-mine-gate.png',"The Mine Gate","A timber portal with a rail line and a rising-sun crest of raw gold and copper marks the way into today's mine.",focus="50% 40%")),
 ('19-lift',F(H+'04-surface-lift.png',"The Surface Lift","Right-click the lodestone in the iron cage to go back to the overworld with everything you carry.",focus="50% 45%")),
 ('20-dispatch',F(H+'05-dispatch.png',"Foreman's Dispatch","Private storage for each player. Open it at the hub booth, at any checkpoint or at the surface depot. It survives every reset.",focus="50% 45%")),
 ('21-depth-board',F(H+'06-depth-board.png',"The Depth Board","A swatch and a sign for each of the four layers shows players what waits below before they head down.",focus="50% 35%")),
 ('22-checkpoints',F(V+'cp.png',"Checkpoints at every staircase","Each stair foot below the Upper Galleries is a station. The first player to step on it opens it for everyone. /dawnmine checkpoints lists them.",focus="50% 30%",labels=[(68,5,"Your Dispatch"),(66,42,"Back to surface")])),
 ('23-structures',F(V+'ms.png',"Mineshafts built into the mine","Every run fits vanilla mineshafts, and structures from mods you install, onto open cave floors. Their chests use that layer's loot.",zoom=1.4,focus="0% 100%")),
]
O='/tmp/promo/dawnmine/v070/out/'
render_all([(*c,O+f'gallery-{k}.png') for k,c in cards])
