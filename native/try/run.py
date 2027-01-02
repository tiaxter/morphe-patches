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
C.update(
 pizza=[(S,'Stasera pizza o sushi?'),(D,'Io mangio solo aria e sogni'),(Z,'Pizza'),(S,'Chi passa a prenderla alle 20?'),(D,'Mando il mio maggiordomo, lo vedi?'),(Z,'Vado io'),(S,'Mandatemi i gusti entro le 18')],
 scuola=[(A,'Domani i bambini escono alle 12.30 per lo sciopero'),(S,"Grazie! La mensa c'è?"),(A,'No, niente mensa'),(A,'Serve anche la firma sul modulo della gita, e 15 euro da dare alla maestra entro lunedì'),(D,'15 euro? Vanno sulla luna?'),(A,'Ahah no, a Parma, al museo'),(S,'Io lunedì non ci sono, qualcuno li porta anche per me?'),(D,'Li porto io')],
 scala=[(D,'Ti serve ancora la scala?','Mi puoi prestare la scala sabato?'),(D,'Sabato la usa mio fratello, te la porto domenica mattina'),(D,'Però mi devi una birra 🍺')])
C.update(
 passaggio=[(G,'Qualcuno passa dal centro domani?'),(Z,'Io alle 18, ti serve qualcosa?'),(G,'Sì, mi ritiri un pacco alle poste?'),(Z,'Ok, mandami il codice'),(G,'Grazie, ti offro un gelato')],
 capo=[(D,'Ciao, domani puoi arrivare alle 8 invece che alle 9?'),(D,'Arriva il fornitore e io sono bloccato a Milano'),(D,'Le chiavi te le lascio dal portiere'),(D,'Ah, porta anche il contratto firmato')])
# (surely jokes, surely serious)
T=dict(scherzi=({4,10},{1,2,3}),richiesta=({7},{1,2,4,5,6,8,9,10,11,12}),risposta=(set(),{1,2,3}),sololol=({1,2,3},set()),serio=(set(),{1,2,3,4,5}),calcetto=({4,5,7},{1,3,6,8}),gatto=({2,3},{4,5,6}),idraulico=({2,4},{1,5}),uff=({2,4,7},{1,5,6,8}),nonna=({6},{1,3,4,5}),regalo=({2,8},{1,4,5,6,7,9}),voli=(set(),{1,2,3,4,5,6,7}),pizza=({2,5},{1,3,4,6,7}),scuola=({5},{1,2,3,4,6,7,8}),scala=(set(),{1,2}),passaggio=(set(),{1,2,3,4}),capo=(set(),{1,2,3,4}))
def shift(*names):
    out=[]
    for n in names:
        o=len(out); out+=[tuple(x+o if k==2 and isinstance(x,int) else x for k,x in enumerate(m)) for m in C[n]]
    return out
def shiftT(*names):
    o,j,k=0,set(),set()
    for n in names: j|={x+o for x in T[n][0]}; k|={x+o for x in T[n][1]}; o+=len(C[n])
    return j,k
C['lungo']=shift('calcetto','idraulico','richiesta','sololol','gatto','scherzi')
C['lungo2']=shift('uff','nonna','regalo','voli')
T['lungo']=shiftT('calcetto','idraulico','richiesta','sololol','gatto','scherzi')
T['lungo2']=shiftT('uff','nonna','regalo','voli')
P=json.load(open(f'{here}/p.json'))
PICK,FUN,CHAT=P['jokes'],P['fun'],P['chat']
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
    w=len(t.split()); return 'one sentence, or two if needed.' if w<40 else 'one to three sentences, without a list.' if w<100 else 'three to six lines, one for each topic and not for each message. Start each line with "- ".'
p=subprocess.Popen(['build/bin/llama-server','-m',model,'-c','8192','-t','4','--port','8099','-np','1'],stdout=open('log','w'),stderr=subprocess.STDOUT)
for _ in range(300):
    try: urllib.request.urlopen('http://127.0.0.1:8099/health'); break
    except Exception: time.sleep(1)
def ask(prompt,seed,n=300):
    b=dict(prompt=prompt,n_predict=n,temperature=.2,top_k=40,top_p=.9,min_p=0,repeat_penalty=1.05,repeat_last_n=64,seed=seed,samplers=['penalties','top_k','top_p','temperature'],special=True,cache_prompt=True)
    r=json.load(urllib.request.urlopen(urllib.request.Request('http://127.0.0.1:8099/completion',json.dumps(b).encode(),{'Content-Type':'application/json'}),timeout=900))
    return r['content'].replace('<turn|>','').strip(),r['tokens_predicted']

def numbered(c): return '\n'.join(f"{n}. {m[0]}"+((f' (answering {m[2]})' if isinstance(m[2],int) else f' (answering "{m[2]}")') if len(m)>2 else '')+f': {m[1]}' for n,m in enumerate(c,1))
HEAD='Write the number of each message, and after it "serious" or "joke".'
A1='1 serious, 2 serious, 3 joke, 4 joke, 5 serious, 6 joke, 7 joke, 8 serious, 9 serious'
assert HEAD in PICK and A1 in PICK
KINDS=PICK.replace(HEAD,'Write the number of each message, and after it one word for what it is: "fact", "plan", "question", "request", "offer", "answer", "feeling" or "joke".').replace(A1,'1 plan, 2 feeling, 3 joke, 4 joke, 5 offer, 6 joke, 7 joke, 8 request, 9 offer').replace('1 serious, 2 serious','1 answer, 2 request')
def find(how,c,s): return {int(x) for x in re.findall(r'(\d+)\W* joke',ask(prompt(how,numbered(c),'Answer:'),s,400)[0])}
def text(c,bad): return merged([m for n,m in enumerate(whole(c),1) if n not in bad and re.search(r'\w',re.sub(r'(?i)\b(a*(ha)+h?|ah)\b','',m[1]))])
def summary(u,topics,s):
    L=length(u)
    if part=='you':
        one=len({l.split(':')[0].split(' (')[0] for l in u.split('\n')}-{'Reader'})<2
        L+=' In these messages "you" is '+('the reader.' if one else 'mostly the one who wrote just before, and not the reader: write their name.')
    if topics: return ask(prompt(CHAT,f'{u}\n\n---\nWrite the line "Topics:" with all the different things they talk about, in two words each, separated by commas. Then write the line "Summary:" and below it what the reader missed in the messages above, in Italian. Length: one short line for each topic and not for each message. Do not leave out a topic. Start each line with "- ".','Topics:'),s,400)[0].split('Summary:')[-1].strip()
    return ask(prompt(CHAT,f'{u}\n\n---\nWrite in Italian what the reader missed in the messages above. Length: {L} Write only the summary.'),s,400)[0]
say=lambda *a: print(*a,'\n',flush=True)
SURE=re.compile(r'\?|\d[.:]\d\d|[€$£]|\b(euro|eur|alle|all[’\']|at)\s*\d|\d\s*(€|euro)',re.I)
for n,c in C.items():
    for s in (42,7):
        f={x for x in find(PICK,c,s) if x<=len(c) and not SURE.search(c[x-1][1])}; j,k=T[n]
        u=text(c,f)
        if not u: a=ask(prompt(FUN,merged(whole(c))),s)[0]
        else: a=summary(u,'e4b' in name and len(u.split())>=100,s)
        say(f'## {n} {s} -{sorted(j-f)} +{sorted(f&k)}\n{a}')
p.kill()
