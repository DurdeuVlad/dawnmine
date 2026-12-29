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

## At every release: the version history

`/history/` shows players what each version has, what came later and what is broken in it. It is made from
`versions.txt`; how to write an entry stands at the top of that file.

1. Write the entry of the new version from its release notes, one per version number, and leave the date empty. It stays
   hidden until the tag exists. A tag without an entry only gets a link to its release notes, and the build says so.
2. If a version is only for one Minecraft version, or a line only true there, start the line with `[1.20.1]`.
3. Go through the `?` lines at the top: a problem that is fixed now becomes a `!` line of the new version, one that was
   found becomes a new `?` line.
4. The Paper plugin has its own numbers and no tags: write its versions, with their date, in `versions-lite.txt` on the
   day they are public.
