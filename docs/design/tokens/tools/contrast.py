import json,sys
def lin(c):
    c=c/255; return c/12.92 if c<=0.04045 else ((c+0.055)/1.055)**2.4
def L(h):
    h=h.lstrip('#'); r,g,b=(int(h[i:i+2],16) for i in (0,2,4)); return 0.2126*lin(r)+0.7152*lin(g)+0.0722*lin(b)
def cr(a,b):
    la,lb=L(a),L(b); hi,lo=max(la,lb),min(la,lb); return (hi+0.05)/(lo+0.05)
t=json.load(open(sys.argv[1],encoding='utf-8'))
def get(theme,name):
    # 'group.key' (e.g. 'mqText.blunder') resolves to color.<group>.<theme>.<key> (v1.1 per-theme groups)
    if '.' in name:
        g,k=name.split('.',1); return t['color'][g][theme][k]['$value']
    v=t['color'][theme][name]['$value']; return v
fails=0
rows=[]
for theme in ('light','dark'):
    for fg,bg,need,why in t['$contrastChecks']:
        a,b=get(theme,fg),get(theme,bg); r=cr(a,b); ok=r>=need
        fails+= not ok
        rows.append(f"{theme:5} {fg:22} on {bg:18} {a} / {b}  {r:5.2f}  need {need}  {'PASS' if ok else 'FAIL'}  ({why})")
for fg,bg,need,why in t.get('$fixedChecks',[]):
    r=cr(fg,bg); ok=r>=need; fails+= not ok
    rows.append(f"fixed {fg} on {bg}  {r:5.2f} need {need} {'PASS' if ok else 'FAIL'} ({why})")
print("\n".join(rows)); print("FAILS:",fails)
