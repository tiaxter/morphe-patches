import json,glob,os,subprocess,sys,time,urllib.request
name,model=sys.argv[1:]
p=subprocess.Popen(['build/bin/llama-server','-m',model,'-c','4096','-t','4','--port','8099','-np','1'],stdout=open('log','w'),stderr=subprocess.STDOUT)
for _ in range(300):
    try: urllib.request.urlopen('http://127.0.0.1:8099/health'); break
    except Exception: time.sleep(1)
def ask(prompt,seed):
    b=dict(prompt=prompt,n_predict=400,temperature=.2,top_k=40,top_p=.9,min_p=0,repeat_penalty=1.05,repeat_last_n=64,seed=seed,samplers=['penalties','top_k','top_p','temperature'],special=True,cache_prompt=True)
    return json.load(urllib.request.urlopen(urllib.request.Request('http://127.0.0.1:8099/completion',json.dumps(b).encode(),{'Content-Type':'application/json'}),timeout=600))['content']
for f in sorted(glob.glob(f'{os.path.dirname(__file__)}/*.{name}.*.txt')):
    for seed in (42,7): print(f"## {os.path.basename(f)} {seed}\n{ask(open(f).read(),seed)}\n",flush=True)
p.kill()
