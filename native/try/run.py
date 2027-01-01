import json,glob,os,subprocess,sys,time,urllib.request
name,model=sys.argv[1:]
p=subprocess.Popen(['build/bin/llama-server','-m',model,'-c','4096','-t','4','--port','8099','-np','1'],stdout=open(name+'.log','w'),stderr=subprocess.STDOUT)
for _ in range(300):
    try: urllib.request.urlopen('http://127.0.0.1:8099/health'); break
    except Exception: time.sleep(1)
def ask(prompt,n):
    b=dict(prompt=prompt,n_predict=n,temperature=.2,top_k=40,top_p=.9,min_p=0,repeat_penalty=1.05,repeat_last_n=64,seed=42,samplers=['penalties','top_k','top_p','temperature'],special=True,cache_prompt=True)
    return json.load(urllib.request.urlopen(urllib.request.Request('http://127.0.0.1:8099/completion',json.dumps(b).encode(),{'Content-Type':'application/json'}),timeout=600))
here=os.path.dirname(__file__)
for f in sorted(glob.glob(f'{here}/{name}-*.txt')):
    t=open(f).read(); kinds={'as in the app':t}
    if name=='LFM':
        kinds['empty thoughts with lines']=t.replace('<think></think>','<think>\n\n</think>\n\n')
        kinds['no thoughts tag']=t.replace('<think></think>','')
        kinds['thinks']=t[:t.rindex('<think></think>')]
    for k,x in kinds.items():
        a=ask(x,1500 if k=='thinks' else 512); m=a['timings']
        print(f"## {os.path.basename(f)} | {k}\n{a['content']}\n[{a.get('stop_type')}, read {m['prompt_n']} at {m['prompt_per_second']:.0f}/s, wrote {m['predicted_n']} at {m['predicted_per_second']:.0f}/s]\n",flush=True)
p.kill()
