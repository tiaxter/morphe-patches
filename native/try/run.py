import json,os,re,subprocess,sys,time,urllib.request
name,part,model=sys.argv[1:]
here=os.path.dirname(os.path.abspath(__file__))
G,D,S,M,A,Z='Giulia','Dario','Sara','Mamma','Anna','Luca'
# Invented chats: (who, text, quoted message: its number, or a text of the reader)
C=dict(
 scherzi=[(G,'Il treno parte alle 7.45'),(G,'Quindi sveglia presto'),(G,'Non so cosa mettere in valigia 😞'),(D,'Niente',3),(G,'Ah'),(D,'Risolto'),(G,'Giusto'),(G,'In fondo sono una minimalista'),(G,'✨✨✨'),(D,'Arrivi in hotel e ti dicono: signora, questa è una camera, non un campo nudisti'),(D,'E tu fai così')],
 richiesta=[(G,'Ragazzi chi prenota per venerdì?'),(D,'Io non posso, ho il dentista alle 18'),(G,'ahahah come sempre'),(S,'Ci penso io'),(S,'Siamo in 6 giusto?'),(G,'7, viene anche Marco'),(D,'Marco mangia per due quindi 8 😂'),(S,'Ok prenoto per 7 alle 20.30 da Gino'),(G,'Meglio alle 21, Dario fa tardi'),(S,'Ok 21'),(S,'Mi mandate 10 euro a testa per la caparra entro domani?'),(D,'Fatto')],
 risposta=[(M,'Sì va bene','Vengo domenica a pranzo?'),(M,'Porta il pane che da noi è chiuso'),(M,'La zia ti saluta')],
 sololol=[(D,'Ho battuto il record mondiale di divano'),(S,'La medaglia te la portiamo lì, non alzarti'),(D,'Impossibile, sono ormai parte del tessuto'),(S,'😂😂')],
 serio=[(S,'Domani lo sciopero dei treni è confermato'),(G,'Io allora lavoro da casa'),(G,'Ti va bene se ci sentiamo alle 15 invece che alle 11?','Ci vediamo alle 11 in ufficio?'),(D,'Io vado in macchina, parto alle 7 e ho due posti'),(S,'Uno lo prendo io grazie')],
 calcetto=[(Z,'Domani calcetto alle 20 al solito campo?'),(D,'Io ci sono, se il ginocchio non chiede il divorzio'),(Z,'Porto io il pallone'),(S,'Tu porta l\'ambulanza',2),(D,'Già prenotata, con minibar'),(Z,'Manca un portiere, conoscete qualcuno?'),(S,'Il gatto di Anna, para tutto'),(Z,'Seriamente, mi serve entro stasera')],
 gatto=[(A,'Il gatto ha distrutto il divano'),(Z,'Mandagli la fattura'),(A,'Ha detto che paga a rate'),(A,'Comunque si è fatto male a una zampa, lo porto dal veterinario alle 17'),(Z,'Oh no, ti accompagno io'),(A,'Grazie, passa alle 16.30')],
 idraulico=[(S,'Ho perso il numero dell\'idraulico e perde il rubinetto'),(D,'Chiama Super Mario'),(S,'Ah ah'),(D,'Costa 3 monete e un fungo'),(G,'Ce l\'ho io, te lo mando dopo pranzo'),(S,'Grazie Giulia')])
C.update(
 uff=[(A,'Riunione spostata a venerdì alle 18'),(D,'Che gioia, proprio quello che sognavo'),(A,'Lo so, scusate'),(S,'Porto il cuscino'),(A,'Serve il report entro giovedì a mezzogiorno, chi lo fa?'),(D,'Lo faccio io'),(S,'Eroe nazionale, ti facciamo una statua'),(A,'Grazie Dario. Mandamelo in PDF')],
 nonna=[(M,'Nonna è caduta ma sta bene, solo un livido'),(Z,'Oddio'),(Z,'Vi serve qualcosa?'),(M,'Se passi prendi le sue medicine in farmacia, sono già pagate'),(Z,'Vado alle 18'),(M,'Lei dice che è stata una mossa di danza'),(Z,'Ahah la solita')],
 regalo=[(G,'Regalo per Marta: borsa o auricolari?'),(D,'Un cavallo'),(G,'Dario...'),(S,"Auricolari, la borsa ce l'ha già"),(D,'Ok auricolari, ma il cavallo resta la mia prima scelta'),(G,'Costano 80 euro, siamo in 4 quindi 20 a testa'),(S,'Ti mando i soldi stasera'),(D,'Io pago in carote'),(G,'Festa sabato alle 19 da lei, non ditele niente!')],
 voli=[(S,'Ho trovato i voli per Lisbona a 89 euro 😍'),(G,'Wow, che date?'),(S,'Dal 12 al 16 marzo'),(D,'Io il 12 lavoro, posso dal 13'),(S,'Dal 13 costano 120'),(G,'Per me va bene uguale'),(S,'Allora prenoto dal 13 entro domani, confermate?')])
# (surely jokes, surely serious)
T=dict(scherzi=({4,10},{1,2,3}),richiesta=({7},{1,2,4,5,6,8,9,10,11,12}),risposta=(set(),{1,2,3}),sololol=({1,2,3},set()),serio=(set(),{1,2,3,4,5}),calcetto=({4,5,7},{1,3,6,8}),gatto=({2,3},{4,5,6}),idraulico=({2,4},{1,5}),uff=({2,4,7},{1,5,6,8}),nonna=({6},{1,3,4,5}),regalo=({2,8},{1,4,5,6,7,9}),voli=(set(),{1,2,3,4,5,6,7}))
def shift(*names):
    out=[]
    for n in names:
        o=len(out); out+=[tuple(x+o if k==2 and isinstance(x,int) else x for k,x in enumerate(m)) for m in C[n]]
    return out
C['lungo']=shift('calcetto','idraulico','richiesta','sololol','gatto','scherzi')
C['lungo2']=shift('uff','nonna','regalo','voli')
read=lambda n: open(f'{here}/{n}.txt').read()
PICK,FUN=read('jokes'),read('fun')
def prompt(system,user,opening=''):
    if 'gemma' not in name: return f'<|im_start|>system\n{system}<|im_end|>\n<|im_start|>user\n{user}<|im_end|>\n<|im_start|>assistant\n{"<think>"+chr(10)*2+"</think>"+chr(10)*2 if "qwen" in name else "<think></think>"}{opening}'
    return f'<|turn>system\n{system}<turn|>\n<|turn>user\n{user}<turn|>\n<|turn>model\n{opening}'
def merged(msgs):
    out=[]
    for m in msgs:
        who,text=m[:2]; q=m[2] if len(m)>2 else None
        if isinstance(q,str): out.append([who,f'Reader: {q}\n{who}: {text}'])
        elif q: out.append([who,f'{who} (answering {q[0]}: "{q[1]}"): {text}'])
        elif out and out[-1][0]==who: out[-1][1]+=' / '+text
        else: out.append([who,f'{who}: {text}'])
    return '\n'.join(o[1] for o in out)
def whole(c): return [(m[0],m[1],c[m[2]-1] if isinstance(m[2],int) else m[2]) if len(m)>2 else m for m in c]
def length(t):
    w=len(t.split()); return 'one sentence, or two if needed.' if w<40 else 'one to three sentences, without a list.' if w<150 else 'three to six lines, one for each topic and not for each message. Start each line with "- ".'
p=subprocess.Popen(['build/bin/llama-server','-m',model,'-c','4096','-t','4','--port','8099','-np','1'],stdout=open('log','w'),stderr=subprocess.STDOUT)
for _ in range(300):
    try: urllib.request.urlopen('http://127.0.0.1:8099/health'); break
    except Exception: time.sleep(1)
def ask(prompt,seed,n=300):
    b=dict(prompt=prompt,n_predict=n,temperature=.2,top_k=40,top_p=.9,min_p=0,repeat_penalty=1.05,repeat_last_n=64,seed=seed,samplers=['penalties','top_k','top_p','temperature'],special=True,cache_prompt=True)
    r=json.load(urllib.request.urlopen(urllib.request.Request('http://127.0.0.1:8099/completion',json.dumps(b).encode(),{'Content-Type':'application/json'}),timeout=900))
    return r['content'].replace('<turn|>','').strip(),r['tokens_predicted']

EX=re.compile(r'Not serious: 3, 4, 6, 7'),re.compile(r'Not serious: none')
HEAD='Write only the numbers of the messages that are not serious, separated by commas, or "none".'
assert HEAD in PICK
BOTH=PICK.replace(HEAD,'Write two lines with the numbers of the messages, separated by commas, or "none": first "Serious:" and then "Not serious:". Each number is in one of them.').replace('Not serious: 3, 4, 6, 7','Serious: 1, 2, 5, 8, 9\nNot serious: 3, 4, 6, 7').replace('Not serious: none','Serious: 1, 2\nNot serious: none')
EACH=PICK.replace(HEAD,'Write the number of each message, and after it "serious" or "joke".').replace('Not serious: 3, 4, 6, 7','Answer: 1 serious, 2 serious, 3 joke, 4 joke, 5 serious, 6 joke, 7 joke, 8 serious, 9 serious').replace('Not serious: none','Answer: 1 serious, 2 serious')
def numbered(c): return '\n'.join(f"{n}. {m[0]}"+((f' (answering {m[2]})' if isinstance(m[2],int) else f' (answering "{m[2]}")') if len(m)>2 else '')+f': {m[1]}' for n,m in enumerate(c,1))
nums=lambda t:{int(x) for x in re.findall(r'\d+',t)}
def cur(c,s): return nums(ask(prompt(PICK,numbered(c),'Not serious:'),s,150)[0].split('\n')[0])
def both(c,s):
    a=ask(prompt(BOTH,numbered(c),'Serious:'),s,300)[0].split('Not serious:'); return nums(a[1].split('\n')[0])-nums(a[0]) if len(a)>1 else set()
def each(c,s): return {int(x) for x in re.findall(r'(\d+)[.:]? joke',ask(prompt(EACH,numbered(c),'Answer:'),s,400)[0])}
def text(c,bad): return merged([m for n,m in enumerate(whole(c),1) if n not in bad and re.search(r'\w',re.sub(r'(?i)\b(a*(ha)+h?|ah)\b','',m[1]))])
OLD='Write in Italian what the reader missed in the messages above.'
def summary(u,long,how,s):
    L=length(u); sy=FACTS; op=''; rem=OLD
    if 'topics' in how:
        rem='Write the line "Topics:" with all the different things they talk about, in two words each, separated by commas. Then write the line "Summary:" and below it what the reader missed in the messages above, in Italian.'; op='Topics:'
    if 'lines' in how or 'topics' in how: L=L.replace('three to six lines, one for each topic and not for each message.','one short line for each topic and not for each message. Do not leave out a topic.')
    if 'plain' in how: rem='Summarize the messages above in Italian.'; op='Summary:'
    return ask(prompt(sy,f'{u}\n\n---\n{rem} Length: {L}'+('' if 'topics' in how else ' Write only the summary.'),op),s,400)
FACTS=read('chat-'+('false' if 'lfm' in name else 'true'))
if part=='pick':
    for how,f in dict(cur=cur,both=both,each=each).items():
        miss=wrong=0; rows=[]
        for n,(jokes,serious) in T.items():
            for s in (42,7):
                b=f(C[n],s); miss+=len(jokes-b); wrong+=len(serious&b); rows.append(f'{n}: {sorted(b)} missed {sorted(jokes-b)} WRONG {sorted(serious&b)}')
        for n in ('lungo','lungo2'): rows.append(f'{n}: {sorted(f(C[n],42))}')
        print(f'## {how} missed={miss} wrong={wrong}\n'+'\n'.join(rows)+'\n',flush=True)
else:
    J=dict(lungo={4,5,7,10,12,21,27,28,29,30,32,33,40,42,46,47},lungo2={2,4,7,14,17,23})
    for how in ('old','lines','topics') if 'gemma' in name else ('plain','lines','topics'):
        for n in ('lungo','lungo2')+(('risposta','calcetto','serio') if 'e4b' not in name else ()):
            bad=J.get(n) or T[n][0]
            for s in (42,7): a,t=summary(text(C[n],bad),0,how,s); print(f'## {how} {n} {s} tokens={t}\n{a}\n',flush=True)
p.kill()
