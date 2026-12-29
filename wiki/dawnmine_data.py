"""Everything the wiki takes from Dawnmine itself.

Ores, monsters, chests and settings come from the newest released version (the
git tag). Set WIKI_REF to build another version.
"""
import html
import json
import random
import re
import sys
from pathlib import Path

import yaml
from PIL import Image

sys.path.insert(0, str(Path(__file__).parent / "shell"))
from base import Base, png  # noqa: E402

E = html.escape
DATA = "src/main/resources/data/dawnmine/"
# ore: name, colours of the specks, pickaxe it needs in the game, what it gives
ORES = {
    "coal_ore": ("Coal", ("1f1f1f", "3a3a3a"), "wooden", "coal"),
    "copper_ore": ("Copper", ("c76f4a", "4f9f82"), "stone", "raw copper"),
    "iron_ore": ("Iron", ("d8af93", "b98a6d"), "stone", "raw iron"),
    "gold_ore": ("Gold", ("fcee4b", "e0a92c"), "iron", "raw gold"),
    "lapis_ore": ("Lapis lazuli", ("2f5bd0", "1b3a96"), "stone", "lapis lazuli"),
    "redstone_ore": ("Redstone", ("ff2a1a", "a01008"), "iron", "redstone"),
    "nether_gold_ore": ("Nether gold", ("fcc94b", "d08a20"), "wooden", "gold nuggets"),
    "diamond_ore": ("Diamond", ("5cf0e6", "1fb5b0"), "iron", "diamonds"),
    "emerald_ore": ("Emerald", ("2be36b", "0f9440"), "iron", "emeralds"),
    "ancient_debris": ("Ancient debris", ("a0785c", "d9b48f"), "diamond", "ancient debris, for netherite"),
    "nether_quartz_ore": ("Nether quartz", ("f2ebe3", "c9b9ad"), "wooden", "quartz"),
}
NETHER_ROCK = {"nether_gold_ore", "ancient_debris", "nether_quartz_ore"}


def words(ref):
    return ref.split(":")[-1].replace("_", " ")


def plain(markdown):
    text = E(re.sub(r"\[([^\]]+)\]\([^)]+\)", r"\1", markdown), quote=False)
    return re.sub(r"`([^`]+)`", r"<code>\1</code>", text)


class Wiki(Base):
    ARCHIVE = ["docs/settings.md", DATA + "ore_catalog", DATA + "encounters", DATA + "loot_table",
               DATA + "mine_rewards"]
    LOGO = "src/main/resources/logo.png"

    def __init__(self, root):
        super().__init__(root)
        self.layers = yaml.safe_load((self.root / "content/layers.yml").read_text("utf-8"))
        self.helps = yaml.safe_load((self.root / "content/monsters.yml").read_text("utf-8"))
        self.layer = {l["id"]: l for l in self.layers}
        ores = self.json("ore_catalog/standard.json")["ores"]
        regions = {r["id"]: r["compositions"] for r in self.json("encounters/standard.json")["regions"]}
        self.rewards = {r["tier"]: r for r in self.json("mine_rewards/standard.json")["rewards"]}
        for l in self.layers:
            found = {}
            for o in ores:
                mod, block = o["block"].split(":")
                key = block.removeprefix("deepslate_")
                if o["tier"] != l["id"]:
                    continue
                if mod == "minecraft" and key not in ORES:
                    raise SystemExit(f"dawnmine_data.py: ORES does not know {block}")
                if mod == "minecraft":
                    name, _, tool, drop = ORES[key]
                    found[key] = {"name": name, "tool": tool, "drop": drop, "icon": f"{l['id']}-{key}", "key": key}
            l["ores"] = list(found.values())
            l["groups"] = sorted(regions[l["id"]], key=lambda c: c["level"])
            levels = [c["level"] for c in l["groups"]]
            l["levels"] = f"{min(levels)} to {max(levels)}"
        self.settings = self.read_settings()

    def json(self, path):
        return json.loads(self.tree[DATA + path])

    def read_settings(self):
        """{heading: [(key, default, text)]} from the tables of docs/settings.md."""
        out, group = {}, None
        for line in self.tree["docs/settings.md"].decode("utf-8").splitlines():
            if line.startswith("## "):
                group = line[3:].split(" (")[0]
            elif line.startswith("| `"):
                key, default, text = [c.strip() for c in line.strip("| ").split(" | ", 2)]
                out.setdefault(group, []).append((key, default, text.rstrip(" |")))
        return out

    # ---- pages of the layers -------------------------------------------

    def pages(self):
        out = {}
        for l in self.layers:
            tips = "\n".join(f"- {t}" for t in l["tips"])
            shots = "\n\n".join(f"{{{{ shot({n!r}, {c!r}) }}}}" for n, c in l["shots"])
            boss = ("\n## The boss\n\nThe Foreman waits here, once per mine. [How to beat him](../play/foreman.md).\n"
                    if l["id"] == "nether" else "")
            out[f"layers/{l['slug']}.md"] = (
                f"---\ntitle: {l['name']}\ndescription: {l['text']}\ntemplate: layer.html\nlayer: {l['id']}\n"
                f"keywords: [layer, ore, mobs, chest, {', '.join(o['name'].lower() for o in l['ores'])}]\n---\n\n"
                f"## Before you go\n\n{tips}\n{boss}\n## Ores\n\n{{{{ ores({l['id']!r}) }}}}\n\n"
                "Ores of other mods are added by the pickaxe they need. `/dawnmine progression` lists the ones "
                "on your server.\n\n"
                f"## Monsters\n\n{{{{ monsters({l['id']!r}) }}}}\n\n"
                f"What the levels mean: [Monster levels](monsters.md).\n\n"
                f"## In the chests\n\n{{{{ chest('chests/{l['id']}_crate') }}}}\n\n"
                + ("" if not shots else f"## Pictures\n\n<div class=\"shots\" markdown=\"1\">\n\n{shots}\n\n</div>\n"))
        return out

    def nav(self, name):
        return [{l["name"]: f"layers/{l['slug']}.md"} for l in self.layers]

    def nav_icon(self, url):
        for l in self.layers:
            if url == f"layers/{l['slug']}/":
                return f"icons/{l['ores'][-1]['icon']}.png"
        return None

    def layer_picture(self, l):
        own = self.root / f"content/pictures/layer-{l['id']}.webp"
        return f"pictures/{own.name}" if own.exists() else f"shots/{l['shot']}.webp"

    # ---- macros --------------------------------------------------------

    def m_ores(self, link, layer):
        rows = "".join(
            f'<tr><td><img class="px block" src="{link(f"icons/{o["icon"]}.png")}" width="32" height="32" alt="">'
            f'<b>{o["name"]}</b></td><td>{o["tool"]} pickaxe</td><td>{o["drop"]}</td></tr>'
            for o in self.layer[layer]["ores"])
        return f"<table><thead><tr><th>Ore</th><th>You need at least</th><th>You get</th></tr></thead><tbody>{rows}</tbody></table>"

    def level(self, n):
        return f'<span class="lv {"y" if n <= 5 else "g" if n <= 8 else "r"}">Lv. {n}</span>'

    def m_monsters(self, link, layer):
        rows = []
        for c in self.layer[layer]["groups"]:
            who = []
            for e in c["entities"]:
                n = e["count"]
                name = words(e["id"])
                many = name[:-1] + "ies" if name.endswith("y") else name + "s"
                who.append(f"{n} {many if n > 1 else name}")
            rows.append(f"<tr><td>{self.level(c['level'])}</td><td>{' and '.join(who)}</td>"
                        f"<td>{E(self.helps.get(c['id'], c['counterplay']))}</td></tr>")
        return ("<table><thead><tr><th>Level</th><th>Group</th><th>What helps</th></tr></thead>"
                f"<tbody>{''.join(rows)}</tbody></table>")

    def m_chest(self, link, table):
        """The vanilla items of a loot table, with the amounts."""
        rows = []
        for pool in self.json(f"loot_table/{table}.json")["pools"]:
            entries = pool["entries"]
            total = sum(e.get("weight", 1) for e in entries)
            for e in entries:
                if not e.get("name", "").startswith("minecraft:"):
                    continue
                count, named = "1", ""
                for fn in e.get("functions", []):
                    n = fn.get("count")
                    if isinstance(n, dict) and "min" in n:
                        count = f"{int(n['min'])} to {int(n['max'])}"
                    if fn["function"].endswith("set_name"):
                        named = " with a name and enchantments"
                rows.append(f"<tr><td><strong>{words(e['name'])}</strong>{named}</td><td>{count}</td>"
                            f"<td>{round(100 * e.get('weight', 1) / total)}%</td></tr>")
        return ("<table><thead><tr><th>Item</th><th>Amount</th><th>Chance per draw</th></tr></thead>"
                f"<tbody>{''.join(rows)}</tbody></table>")

    def m_settings(self, link, group):
        if group not in self.settings:
            raise SystemExit(f"docs/settings.md of {self.ref} has no table '{group}'")
        return "\n".join(
            f'<div class="setting"><h3 id="{re.sub("[^a-z0-9]+", "-", key.lower()).strip("-")}">{plain(key)}</h3>'
            f'<p>{plain(text)}</p><p class="meta">Default: {plain(default)}</p></div>'
            for key, default, text in self.settings[group])

    # ---- files ---------------------------------------------------------

    def files(self):
        out = super().files()
        for l in self.layers:
            for o in l["ores"]:
                rock = "6e2424" if o["key"] in NETHER_ROCK - {"ancient_debris"} else l["rock"]
                out[f"icons/{o['icon']}.png"] = png(block(rock, ORES[o["key"]][1], o["key"]))
        return out


def block(rock, specks, seed):
    """One ore block, 16 by 16: rock with some noise, and clusters of the ore."""
    rnd = random.Random(seed)
    base = [int(rock[i:i + 2], 16) for i in (0, 2, 4)]
    im = Image.new("RGBA", (16, 16))
    for x in range(16):
        for y in range(16):
            d = rnd.choice((-12, -6, 0, 0, 6, 12))
            im.putpixel((x, y), tuple(max(0, min(255, c + d)) for c in base) + (255,))
    light, dark = [tuple(int(s[i:i + 2], 16) for i in (0, 2, 4)) + (255,) for s in specks]
    for cx, cy in ((3, 3), (11, 2), (7, 7), (2, 11), (12, 10), (7, 13)):
        shape = rnd.choice((((0, 0), (1, 0), (2, 0), (1, 1), (0, 1)), ((0, 1), (1, 0), (1, 1), (2, 1), (2, 2)),
                            ((0, 0), (0, 1), (1, 1), (1, 2), (2, 1))))
        for i, (dx, dy) in enumerate(shape):
            x, y = min(15, cx + dx), min(15, cy + dy)
            im.putpixel((x, y), light if i % 2 == 0 else dark)
    return im
