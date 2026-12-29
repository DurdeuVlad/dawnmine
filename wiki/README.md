# The Dawnmine wiki

Made for <https://durdeuvlad.github.io/dawnmine/>. A push to `main` that touches the wiki, or a new
release, builds and publishes it (`.github/workflows/wiki.yml`). A pull request only builds it.

## Build it on your computer

```
pip install -r wiki/requirements.txt
cd wiki
mkdocs serve
```

Then open <http://127.0.0.1:8000/dawnmine/>. You need the git tags: `git fetch --tags`.

The build stops on a dead link, a missing picture, a heading that does not exist, or an em dash.

## Where things are

| Path | What it is |
|---|---|
| `docs/` | the pages people wrote |
| `content/layers.yml`, `content/monsters.yml` | the written half of the four layer pages |
| `dawnmine_data.py` | the other half: ores, monsters, chests and settings of the newest release. Draws the ore blocks |
| `content/pictures/` | pictures made in Blender (`.webp`, 1280 by 720). `layer-upper.webp`, `layer-middle.webp`, `layer-chaos.webp` and `layer-nether.webp` replace the pictures on the front page |
| `brand/`, `templates/` | the looks: dawn at the top, then one band of rock per layer |
| `shell/` | search, menu, page layout, checks. The same in the wikis of all Dwurdy mods |

## It describes the released version

Ores, monsters, chests and the settings tables come from the newest `vX.Y.Z` tag. A new setting in
`docs/settings.md` appears by itself. The other pages are written by hand: read the changes and correct them at every
release. To preview the next version: `WIKI_REF=HEAD mkdocs serve`.

Dawnmine Lite is on one page, `docs/lite/index.md`, written from `paper/README.md`.
