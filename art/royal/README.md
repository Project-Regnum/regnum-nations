# Royal interface artwork

`paint.py` is the editable pixel source for the icon sheet, eight frame finishes,
brocade and cloth standard. The icon paths are authored on a 16×16 pixel grid
with separate material palettes. The 12×12 corner and edge cells are tiled by
the client. The standard takes its shield from the existing server heraldry
record. Independent towns use their disclosed political color and the gate emblem.

`panoramas.png` is the original ImageGen atlas with three horizontal
illustrations. Its rows depict a riverside town, a royal chamber and a folded
political atlas. It contains art only. The client renders labels, badges and
icons separately in the selected language.

Run `python art/royal/paint.py` with Pillow to regenerate the assets in
`src/main/resources/assets/regnum-nations/textures/gui/royal/`. Repack the mod
to see the changes. Keep the atlas cell order in sync with `RoyalGraphics`.

`chapters.png` adds three original chapter illustrations. Its equal rows depict
townspeople in a market, a treaty at a scribe's table and opposing standards on
a castle rampart. The generator crops each row into a separate client texture.
