"""Editable pixel sources for the Royal UI. Run with Python and Pillow from any directory."""
from pathlib import Path
from PIL import Image, ImageDraw

SOURCE = Path(__file__).resolve().parent
OUTPUT = SOURCE.parents[1] / "src/main/resources/assets/regnum-nations/textures/gui/royal"
OUTPUT.mkdir(parents=True, exist_ok=True)

GOLD = ("#372a23", "#8f5e38", "#c89953", "#f1ce86")
STONE = ("#1a2225", "#536565", "#9eaa99", "#e1ddba")
RED = ("#352029", "#6f3340", "#ba5653", "#efaa83")
GREEN = ("#172b29", "#3a6659", "#79aa87", "#c9dcac")
BLUE = ("#1c2839", "#3d6173", "#70a6ae", "#ceebdc")

# Each path is laid out in a 16-pixel cell. Characters refer to palette entries above.
def icon(palette, shapes):
    sprite = Image.new("RGBA", (16, 16))
    draw = ImageDraw.Draw(sprite)
    for shade, points in shapes:
        xy = [(int(p, 16) >> 4, int(p, 16) & 15) for p in points.split()]
        if len(xy) == 1:
            draw.point(xy[0], palette[shade])
        elif len(xy) == 2:
            draw.line(xy, palette[shade])
        else:
            draw.polygon(xy, palette[shade])
    return sprite

# Order follows RoyalGraphics.Icon.
ICONS = [
    (GOLD, [(0,"15 36 58 77 66 85 a8 d5 e5 cb ce 3e 3b"),(2,"25 58 85 b8 e5 cb 4b"),(3,"66 85 97"),(1,"4b cb cc 4c"),(3,"4c cc"),(2,"4e ce"),(3,"84")]),  # crown
    (STONE, [(0,"12 52 56 a6 a2 e2 ee 1e"),(2,"23 33 34 44 43 53 57 a7 a3 b3 b4 c4 c3 d3 dd 2d"),(1,"29 d9 dd 2d"),
              (3,"25 55"),(3,"a5 d5"),(3,"28 d8"),(0,"6d 6a 79 89 9a 9d"),(1,"79 89 9a 9b 8a 7a 6b 6a"),
              (3,"3b 4b"),(3,"bb cb")]),  # gate
    (BLUE, [(0,"14 52 6a 84 c2 e6 ee 1e"),(2,"24 43 54 56 47 36"),(3,"34 44"),(2,"a5 b3 c3 d5 c7 b7"),(3,"b4 c4"),
             (1,"1d 2a 47 58 69 ac b8 c8 da ed"),(3,"64 73 93 a4 a7 97 88 78 67"),(2,"6a 87 9a bd 4d"),(3,"7a 9a")]), # people
    (GOLD, [(0,"16 82 e6 e8 d8 dd ee 1e 2d 28 18"),(2,"26 82 d6"),(3,"47 b7"),(2,"39 49 4c 3c"),(2,"79 89 8c 7c"),(2,"b9 c9 cc bc"),(3,"2d dd"),(1,"2e de")]),  # government
    (GOLD, [(0,"24 d4 e5 e8 c8 cc bd 3d 2c"),(3,"35 d5 c7 cc 4c 4a 3a"),(1,"54 b4"),(1,"46 a6"),(1,"48 98"),(1,"4a 7a"),(1,"9a aa bb bc ad 9d 8c 8b"),(2,"9b ab ac 9c")]),  # treaty
    (STONE, [(0,"12 32 c9 e8 e9 ca dc cd bc ba 9c 9e 8e 8d 23"),(0,"d2 e2 dd bd ba 77 3b 2c 1c 1a 38 49"),(3,"22 42 c9 b9 33"),(2,"d2 e2 d5 6b 5a"),(3,"d3 7a"),(1,"29 5c"),(3,"19 4c"),(1,"a9 de"),(2,"b9 db")]),  # crossed swords
    (GOLD, [(0,"34 a4 d7 dd ae 3e 1c 17"),(1,"37 97 d9 dd ae 3e 1c 18"),(2,"28 47 98 c9 ac 4c 2b"),(3,"39 89"),(2,"53 a3 b4 a5 55 44"),(3,"54 a4"),(2,"55 a5 a8 58"),(3,"56 a6")]),  # coins
    (BLUE, [(0,"14 53 83 c2 e4 ec ad 8c 5d 1e"),(3,"24 53 86 63"),(2,"24 63 6b 2d"),(3,"63 84 c3 cb 8c 6b"),(2,"c3 e4 eb cb"),(1,"38 57 68 8a b9 d8"),(1,"8a 88 97 c7")]),  # map
    (GREEN, [(0,"14 71 d4 eb ae 5e 1b"),(2,"24 71 c4 e9 ac 5d 2a"),(3,"43 93"),(1,"28 5b 8a b7 e8 db 9a 7c 4a"),(3,"55 76 69"),(3,"b6 c8")]),  # land
    (RED, [(0,"23 d3 e4 db b8 8c 5b 38 2d"),(2,"34 d4 c9 a8 8b 58 46 4c 3d"),(3,"44 c4"),(1,"55 c5"),(3,"56 96")]),  # standard
    (STONE, [(0,"63 73 83 a4 b6 a8 88 8a bc cd ce 2e 2c 4b 6a 68 47 45"),(2,"63 83 a4 a7 88 8a ac bc bd 3d 4c 6b 7a 78 58 46 54"),(3,"64 84"),(3,"55 57"),(3,"5c 8c")]),  # citizen
    (GOLD, [(0,"42 a2 c4 cc 8f 6e 3b 33"),(2,"43 b3 bb 7e 4b"),(1,"83 b3 bb 7e 8b"),(3,"53 a3"),(3,"88 67 56 66 87 a5 a6")]),  # shield
    (GOLD, [(0,"67 97 99 69 78 7c"),(2,"78 88"),(3,"78"),(2,"7a 8b"),(3,"7b")]), # socket
    (GOLD, [(0,"47 74 b7 b8 8b 4b"),(2,"57 75 86 67 6a 5a"),(3,"75 95"),(2,"a6 b7 a9 8a"),(3,"a6 b7")]),  # reload
    (GOLD, [(0,"35 82 85 c5 cc 8c 8e 35"),(2,"45 82 85 c5 cb 8b 8d"),(3,"45 82"),(1,"78 b8")]),  # back
    (RED, [(0,"44 64 87 b4 c5 98 cb bc 89 5c 4b 78 45"),(2,"55 bB"),(2,"b5 5b"),(3,"55"),(3,"b5")]), # close
    (BLUE, [(0,"25 44 84 a6 a9 cd be 9b 4b 29"),(2,"26 45 85 a7 99 7b 4a 28"),(3,"46 86"),(3,"37 39"),(2,"9a cc"),(3,"9a bb")]), # search
    (GOLD, [(0,"42 62 ac 8e 4d 5b 78 46"),(2,"53 73 b8 7d 5c 88"),(3,"53 98"),(1,"98 7c")]), # forward
    (GREEN, [(0,"25 55 65 77 75 d2 e3 c9 9d 7d 58 3a"),(3,"35 55 76 97 c4 d4 b8 9a 7a 57 48"),(2,"4a 76 88 b6 a9 7c 5b"),(3,"7c 9c")]), # peace
    (GOLD, [(0,"17 67 65 94 a2 d3 d6 e7 eb 1b"),(2,"28 d8 da 2a"),(1,"4a 99"),(3,"75 a3 b3 c5 96 87"),(2,"97 c5 b7")]), # ballot
    (GOLD, [(0,"17 65 72 97 e7 eb 9b 9f 6f 6b 1b"),(2,"28 78 74 87 98 d8 da 9a 9d 7d 7a 2a"),(3,"28 d8 89"),(3,"79 89 8c 7c")]), # add
    (RED, [(0,"27 d7 db 2b"),(2,"38 c8 ca 3a"),(3,"38 c8")]), # remove
    (GOLD, [(0,"2d 39 a2 d5 6c 3e"),(2,"39 a2 c4 5b"),(3,"49 b3"),(3,"3d 4a 6c")]), # edit
    (GREEN, [(0,"35 66 79 c4 d5 7d 3a"),(2,"46 78 b4 c5 7b 48"),(3,"78 b4")]), # confirm
    (BLUE, [(0,"24 d4 d7 a9 ac 7e 7a 27"),(2,"35 c5 a8 9a 9b 8c 89 47"),(3,"35 c5")]), # filter
    (STONE, [(0,"17 45 74 95 a7 e7 cc 4c"),(2,"38 56 75 86 a8 c8 bb 5b"),(3,"48 76 88 68"),(1,"ab c9")]), # council
    (GOLD, [(0,"23 b3 d5 e7 ee 2e"),(2,"34 b4 d6 27"),(3,"35 c5"),(1,"27 e7 ed 2d"),(2,"38 d8"),(3,"78 98 9b 7b")]), # treasury
    (RED, [(0,"13 53 56 a6 a3 e3 ee 1e"),(2,"24 44 48 b8 b4 d4 dd 2d"),(3,"29 d9"),(1,"2a da"),(0,"6d 6b 9b 9d")]), # siege
    (GOLD, [(0,"17 35 55 76 a4 c5 e8 bc 9d 7c 5c"),(2,"28 46 57 76 a5 c6 d8 ba 9b 7b 5a"),(3,"65 86 a6 85"),(1,"68 88 aa"),(3,"5b 8c")]), # alliance
    (RED, [(0,"61 91 de 1e"),(2,"72 82 cd 2d"),(3,"76 86 88 78"),(3,"7a 8a")]), # alert
    (BLUE, [(0,"15 81 e5 ea 8e 1a"),(2,"25 81 d5 89"),(3,"25 81 95 88"),(1,"29 89 d5 da 8d 3a")]), # layers
]
atlas = Image.new("RGBA", (128, 64))
for index, (palette, shapes) in enumerate(ICONS):
    atlas.paste(icon(palette, shapes), (index % 8 * 16, index // 8 * 16))
atlas.save(OUTPUT / "icons.png")

def stripe(cell, light, mid, dark):
    draw = ImageDraw.Draw(cell)
    draw.line((0, 1, 11, 1), dark)
    draw.line((0, 2, 11, 2), mid)
    draw.line((0, 3, 11, 3), light)
    draw.line((0, 4, 11, 4), dark)
    draw.line((0, 7, 11, 7), dark)
    for x in (2, 8):
        draw.point((x, 2), light)
        draw.point((x + 1, 3), mid)

style = Image.new("RGBA", (96, 96))
frames = [
    ("#f2cd83", "#977047", "#402d26"),   # frame
    ("#aa8760", "#655343", "#342c2a"),   # default
    ("#f4d498", "#be9260", "#524335"),   # hover
    ("#dba457", "#936940", "#674637"),   # pressed
    ("#cce0aa", "#719782", "#3c5a52"),   # selected
    ("#7a7568", "#585249", "#322c29"),   # disabled
    ("#ed9a87", "#9d5657", "#462e33"),   # danger
    ("#f6e9bf", "#b99b62", "#524335"),   # focus
]
for index, (light, mid, dark) in enumerate(frames):
    edge = Image.new("RGBA", (12, 12))
    stripe(edge, light, mid, dark)
    corner = Image.new("RGBA", (12, 12))
    draw = ImageDraw.Draw(corner)
    draw.line([(1, 11), (1, 5), (5, 1), (11, 1)], dark, width=3)
    draw.line([(3, 11), (3, 5), (5, 3), (11, 3)], light)
    draw.line([(5, 11), (5, 7), (7, 5), (11, 5)], mid)
    draw.line([(7, 10), (10, 7)], dark, width=3)
    draw.polygon([(8, 5), (10, 7), (8, 9), (6, 7)], mid)
    draw.point((8, 6), light)
    for col, tile in enumerate([corner, edge, corner.transpose(Image.Transpose.FLIP_LEFT_RIGHT),
                                edge.transpose(Image.Transpose.TRANSPOSE), edge.transpose(Image.Transpose.ROTATE_270),
                                corner.transpose(Image.Transpose.FLIP_TOP_BOTTOM),
                                edge.transpose(Image.Transpose.FLIP_TOP_BOTTOM), corner.transpose(Image.Transpose.ROTATE_180)]):
        style.paste(tile, (col * 12, index * 12))
style.save(OUTPUT / "frames.png")

tile = Image.new("RGB", (48, 48), "#152125")
draw = ImageDraw.Draw(tile)
for center in ((0, 0), (48, 0), (0, 48), (48, 48), (24, 24)):
    x, y = center
    draw.line([(x-23,y), (x,y-23), (x+23,y), (x,y+23), (x-23,y)], "#202d30")
    draw.line([(x-19,y), (x,y-19), (x+19,y), (x,y+19), (x-19,y)], "#18272a")
    for dx, dy in [(0, 8), (8, 0), (0, -8), (-8, 0)]:
        draw.line([(x+dx,y+dy),(x+dx//2-dy//3,y+dy//2+dx//3),(x,y),
                   (x+dx//2+dy//3,y+dy//2-dx//3),(x+dx,y+dy)], "#233134")
    draw.point((x,y), "#38423e")
tile.save(OUTPUT / "brocade.png")

standard = Image.new("RGBA", (64, 80))
draw = ImageDraw.Draw(standard)
draw.polygon([(7, 12), (57, 12), (57, 59), (32, 78), (7, 59)], fill="#0e151b")
draw.polygon([(8, 9), (55, 9), (55, 56), (32, 74), (8, 56)], fill="#937049")
draw.polygon([(10, 10), (53, 10), (53, 55), (32, 71), (10, 55)], fill="#26404a")
for x in range(11, 54, 3):
    draw.line((x, 10, x, 54 - min(x-11, 53-x)//4), "#2b4852" if x%2 else "#223941")
draw.line([(10, 10), (10, 55), (32, 71), (53, 55), (53, 10)], "#bf985c")
for x in range(11, 54, 4):
    y = 70 - abs(32-x)*3//4
    draw.line((x, y, x, y+4), "#cd9b51")
    draw.point((x, y+3), "#f4ce7f")
draw.rectangle((2, 5, 61, 10), "#3b2923")
draw.line((2, 6, 61, 6), "#d6a560")
for x in (1, 8, 27, 51, 59):
    draw.rectangle((x, 4, x+3, 10), "#ae793e")
    draw.line((x, 5, x, 9), "#ecbf75")
standard.save(OUTPUT / "standard.png")

if (SOURCE / "panoramas.png").exists():
    art = Image.open(SOURCE / "panoramas.png").convert("RGB")
    for row, name in enumerate(("town", "court", "atlas")):
        crop = art.crop((0, row*art.height//3, art.width, (row+1)*art.height//3))
        crop.resize((384, 128), Image.Resampling.BOX).save(OUTPUT / f"{name}.png")

if (SOURCE / "chapters.png").exists():
    art = Image.open(SOURCE / "chapters.png").convert("RGB")
    for row, name in enumerate(("registry", "diplomacy", "war")):
        crop = art.crop((0, row*art.height//3, art.width, (row+1)*art.height//3))
        crop.resize((384, 128), Image.Resampling.BOX).save(OUTPUT / f"{name}.png")

gauge = Image.new("RGB", (8, 4))
draw = ImageDraw.Draw(gauge)
for y, colors in enumerate(("#f0ab88", "#ac534e", "#b9e2ab", "#659779")):
    draw.line((0, y, 7, y), colors)
    draw.point((7, y), "#293539")
gauge.save(OUTPUT / "gauge.png")
