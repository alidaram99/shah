import json,re,sys
t=json.load(open(sys.argv[1],encoding='utf-8')); kt=open(sys.argv[2],encoding='utf-8').read()
bad=0; n=0
for theme,block in (('light','val LightShahColors'),('dark','val DarkShahColors')):
    s=kt.index(block); e=kt.index('isDark',s); seg=kt[s:e]
    for k,v in t['color'][theme].items():
        m=re.search(r'\b'+k+r' = Color\(0x([0-9A-F]{8})\)',seg); n+=1
        if not m: print('missing',theme,k); bad+=1; continue
        hexv='#'+m.group(1)[2:]
        if hexv.upper()!=v['$value'].upper(): print('diff',theme,k,hexv,v['$value']); bad+=1
for k,v in t['moveQuality'].items():
    if k.startswith('$'): continue
    m=re.search(r'\n\s*'+k.capitalize()+r'\(Color\(0xFF([0-9A-F]{6})\), Color\(0xFF([0-9A-F]{6})\)',kt); n+=1
    if not m or '#'+m.group(1)!=v['color'] or '#'+m.group(2)!=v['onColor']: print('mq diff',k); bad+=1
# v1.1 mqText: LightMqText / DarkMqText maps in ShahTokens.kt
for theme,block in (('light','val LightMqText'),('dark','val DarkMqText')):
    i=kt.index(block); e=kt.index(chr(10)+')',i); seg=kt[i:e]
    for k,v in t['color']['mqText'][theme].items():
        m=re.search(r'MoveQuality\.'+k.capitalize()+r' to Color\(0xFF([0-9A-F]{6})\)',seg); n+=1
        if not m or '#'+m.group(1)!=v['$value'].upper(): print('mqText diff',theme,k); bad+=1
for k,v in t['board']['themes'].items():
    m=re.search(r'BoardTheme\("'+k+r'", Color\(0xFF(\w{6})\), Color\(0xFF(\w{6})\), Color\(0xFF(\w{6})\), Color\(0xFF(\w{6})\)\)',kt); n+=1
    if not m or ['#'+x for x in m.groups()]!=[v['light'],v['dark'],v['coordOnLight'],v['coordOnDark']]: print('board diff',k); bad+=1
print('checked',n,'mismatches',bad)
