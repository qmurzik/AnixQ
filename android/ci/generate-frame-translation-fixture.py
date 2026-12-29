#!/usr/bin/env python3
"""Deterministic, silent, locally generated CJK frame-translation fixture."""
from pathlib import Path
import argparse, json, math, subprocess
from PIL import Image, ImageDraw, ImageFont, ImageFilter

parser = argparse.ArgumentParser()
parser.add_argument("--out", type=Path, default=Path(__file__).parent / "frame-translation.mp4")
parser.add_argument("--font", default="/usr/share/fonts/opentype/noto/NotoSansCJK-Bold.ttc")
args = parser.parse_args()
W,H,FPS=1280,720,24
scenes = [
    (0, 4, "ja", ["次のステージへ進みますか？", "はい", "いいえ"]),
    (4, 7, None, []),
    (7, 11, "zh", ["任务已经完成", "领取奖励"]),
    (11, 15, "ko", ["새로운 지역이 열렸습니다", "계속하기"]),
    (15, 18, None, ["Уже переведено на русский"]),
    (18, 22, "ja", ["魔法の扉が開きました"]),
]
fonts = {lang: ImageFont.truetype(args.font, size, index=idx) for lang, size, idx in [
    ("ja",54,0),("zh",58,2),("ko",54,1),(None,48,0)]}
out=args.out
out.parent.mkdir(parents=True, exist_ok=True)
cmd=["ffmpeg","-v","error","-y","-f","rawvideo","-pix_fmt","rgb24","-s",f"{W}x{H}","-r",str(FPS),"-i","-","-c:v","libx264","-preset","fast","-crf","20","-pix_fmt","yuv420p","-an","-movflags","+faststart",str(out)]
proc=subprocess.Popen(cmd, stdin=subprocess.PIPE)
for i in range(scenes[-1][1]*FPS):
    t=i/FPS
    start,end,lang,lines=next(s for s in scenes if s[0]<=t<s[1])
    im=Image.new("RGB",(W,H),(15,29,53))
    d=ImageDraw.Draw(im)
    # Subtle motion prevents a raw-frame hash from treating identical text as a new translation.
    for j in range(8):
        x=int((j*193+t*29)%W)
        y=int(50+j*83 + 18*math.sin(t+j))
        d.ellipse((x-18,y-18,x+18,y+18), fill=(31+4*j,62+5*j,91+8*j))
    if lines:
        d.rounded_rectangle((94,130,1186,550),radius=30,fill=(10,45,91),outline=(116,202,240),width=3)
        layer=Image.new("RGBA",(W,H))
        ld=ImageDraw.Draw(layer)
        for k,line in enumerate(lines):
            y=250+k*100
            ld.text((W//2,y),line,fill=(155,218,250,255),font=fonts[lang],anchor="mm")
        im=Image.alpha_composite(im.convert("RGBA"),layer.filter(ImageFilter.GaussianBlur(radius=(4 if lang=="ja" and start==0 else .7))))
        im=Image.alpha_composite(im, layer).convert("RGB")
    proc.stdin.write(im.tobytes())
proc.stdin.close()
if proc.wait()!=0: raise SystemExit("ffmpeg failed")
out.with_suffix(".json").write_text(json.dumps({
    "width":W,"height":H,"fps":FPS,"durationSeconds":scenes[-1][1],
    "scenes":[{"from":s,"until":e,"language":lang,"visibleText":lines,"expectedOcrText":lines if lang else []} for s,e,lang,lines in scenes]
},ensure_ascii=False,indent=2)+"\n")
