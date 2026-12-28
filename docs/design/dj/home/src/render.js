// Draws the strip over the app's own home screens (rendered by DjHomeBases.kt; see the README).
// node render.js <folder with the home screens> <output folder>
const {chromium}=require('playwright'),fs=require('fs'),path=require('path');
const [,,base,out]=process.argv, repo=path.resolve(__dirname,'../../../../..');
const b64=(f,m)=>`data:${m};base64,${fs.readFileSync(f).toString('base64')}`;
const font=b64(repo+'/app/src/main/res/font/roboto_flex.ttf','font/ttf');
const C={
 night:{glass:'rgba(11,19,24,.94)',solid:'#080C14',text:'#EEF1F7',sec:'#AAB3C8',track:'#24323A',edge:'rgba(255,255,255,.14)',now:'#A78BFA',next:'#FFC24A',on:'#06251A',halo:'#06080D'},
 day:{glass:'rgba(244,246,250,.95)',solid:'#F4F6FA',text:'#0E121B',sec:'#4A5468',track:'#D3DAE3',edge:'rgba(14,18,27,.2)',now:'#6A3FD1',next:'#8A5A00',on:'#FFFFFF',halo:'#FFFFFF'}};
const icon=(c,s=34)=>`<svg width="${s}" height="${s}" viewBox="0 0 24 24" fill="${c}"><path d="M3 5h11v2H3zM3 9.5h11v2H3zM3 14h7v2H3z"/><path d="M13 13.5v7l6-3.5zM19.6 13.5h1.9v7h-1.9z"/></svg>`;
const chev=(c,l)=>`<svg width="26" height="26" viewBox="0 0 24 24" fill="none" stroke="${c}" stroke-width="3" stroke-linecap="round" stroke-linejoin="round"><path d="${l?'M15 5l-7 7 7 7':'M9 5l7 7-7 7'}"/></svg>`;
const G={orbit:{x:580,y:50,w:492,h:72,r:18,cx:1000,cy:56,cs:72,cr:36},deck:{x:698,y:40,w:408,h:84,r:14,cx:1038,cy:40,cs:68,cr:14}};
// What the strip says. lead: the small word before the title; right: the time.
const S={
 parked:{lead:'Next:',title:'Glass Harbour',line:'Mira Sol',right:'0:18',bar:'next'},
 coming:{lead:'Next:',title:'Glass Harbour',line:'',right:'0:18',bar:'next'},
 docked:{lead:'Next:',title:'Glass Harbour',line:'',right:'0:42',bar:'next'},
 asked:{lead:'Next:',title:'Glass Harbour',line:'Next again: change now',right:'0:06',bar:'next',strong:1},
 loading:{lead:'Next:',title:'Glass Harbour',line:'Changes as soon as it is ready',right:'',bar:'next',strong:1},
 mixing:{lead:'Mixing:',title:'Glass Harbour',line:'',right:'0:05',bar:'next',prog:.55},
 fresh:{lead:'Now:',title:'Glass Harbour',line:'',right:'',bar:'now'},
 choosing:{lead:'',title:'Copper Sky',line:'2 of 5 · push to play next',choose:1},
 open:{lead:'',title:'Open Auto DJ',line:'Turn on for the songs',choose:1},
 none:{lead:'',title:'Looking for the next song',line:'',right:'',bar:'next'},
 paused:{lead:'Next:',title:'Glass Harbour',line:'Paused',right:'',bar:'next'}};
function strip(k,look,c,g,ring){const s=S[k],ch=s.choose,deck=look==='deck';
 const text=ch?c.on:c.text,sec=ch?c.on:c.sec;
 return `<div style="position:absolute;left:${g.x}px;top:${g.y}px;width:${g.w}px;height:${g.h}px;border-radius:${g.r}px;background:${ch?c.now:deck?c.solid:c.glass};${deck&&!ch?`border:1.5px solid ${c.edge};`:''}${ring?`box-shadow:0 0 0 4px ${c.halo},0 0 0 10px ${c.text};`:''}overflow:${ring?'visible':'hidden'};display:flex;align-items:center;box-sizing:border-box;padding:0 16px;gap:12px">
 ${ch?chev(c.on,1):`<div style="flex:none;width:5px;height:${g.h-24}px;border-radius:3px;background:${c[s.bar]}"></div>`}
 <div style="flex:1;min-width:0;${s.prog!=null?'padding-bottom:8px':''}"><div class="fit" style="font-size:26px;line-height:31px;font-weight:800;color:${text};white-space:nowrap;overflow:hidden;text-overflow:ellipsis">${s.lead?`<span style="font-weight:600;color:${sec}">${s.lead}</span> `:''}${s.title}</div>
 ${s.line?`<div style="font-size:20px;line-height:24px;font-weight:${s.strong?700:500};color:${s.strong?c.next:sec};white-space:nowrap;overflow:hidden;text-overflow:ellipsis">${s.line}</div>`:''}</div>
 ${s.right?`<div style="flex:none;font-size:38px;font-weight:800;color:${c.text};font-variant-numeric:tabular-nums">${s.right}</div>`:''}${ch?chev(c.on,0):''}
 ${s.prog!=null?`<div style="position:absolute;left:33px;right:16px;bottom:9px;height:6px;border-radius:3px;background:${c.track}"><div style="width:${s.prog*100}%;height:6px;border-radius:3px;background:${c.next}"></div></div>`:''}</div>`}
const chip=(look,c,g)=>`<div style="position:absolute;left:${g.cx}px;top:${g.cy}px;width:${g.cs}px;height:${g.cs}px;border-radius:${g.cr}px;background:${look==='deck'?c.solid:c.glass};border:2px solid ${c.edge};box-sizing:border-box;display:flex;align-items:center;justify-content:center">${icon(c.text)}</div>`;
// The mark on the song's ring (ORBIT) or bar (DECK): where the mix starts.
function mark(look,c,at){if(at==null)return '';
 if(look==='deck'){const x=962+256*at;return `<div style="position:absolute;left:${x-4}px;top:649px;width:8px;height:16px;border-radius:4px;background:#FFC24A;box-shadow:0 0 0 2px #14171E"></div>`}
 const a=(at*360-90)*Math.PI/180,p=r=>`${1160+r*Math.cos(a)},${600+r*Math.sin(a)}`;
 return `<svg style="position:absolute;left:0;top:0" width="1280" height="720"><path d="M${p(64)}L${p(82)}" stroke="${c.halo}" stroke-width="13" stroke-linecap="round"/><path d="M${p(64)}L${p(82)}" stroke="${c.next}" stroke-width="8" stroke-linecap="round"/></svg>`}
const page=(inner,img,css='')=>`<style>@font-face{font-family:RF;src:url(${font});font-weight:100 1000}*{font-family:RF}body{margin:0;width:1280px;height:720px;position:relative;overflow:hidden;${css}}</style>${img?`<img src="${b64(img,'image/png')}" style="position:absolute;left:0;top:0">`:''}${inner}`;
(async()=>{const b=await chromium.launch(),p=await b.newPage({viewport:{width:1280,height:720}});
 const save=async(n,h)=>{await p.setContent(h);await p.evaluate(async()=>{await document.fonts.ready;for(const e of document.querySelectorAll(".fit"))for(let z=26;z>20&&e.scrollWidth>e.clientWidth;)e.style.fontSize=(z-=2)+"px"});await p.screenshot({path:`${out}/${n}.png`})};
 fs.mkdirSync(out,{recursive:true});
 const shots=[['1-idle','idle',null,.783],['2-change-coming','now','coming',.783],['3-next-pressed','now','asked',.733],['4-mixing','mix','mixing',null],['5-new-song','new','fresh',.86],['6-choosing','idle','choosing',.783],['7-lyrics-before','lyr1','lyrics',.783],['7b-change-coming-parked','parked','parked',.783],['8-lyrics-after','lyr2','lyrics',.86]];
 for(const look of ['orbit','deck'])for(const t of ['night','day'])for(const [n,bs,k,m] of shots){
  if(look==='deck'&&(n[0]==='5'||n[0]==='8'))continue;
  const c=C[t],g=G[look];
  await save(`${n}-${look}-${t}`,page((k==='lyrics'?'':k?strip(k,look,c,g,k==='choosing'):chip(look,c,g))+mark(look,c,m),`${base}/${bs}-${look}-${t}.png`))}
 for(const t of ['night','day']){const c=C[t],bg=t==='night'?'#1D2433':'#E4DFD2';
  const rows=[['Change coming, driving','coming'],['Change coming, parked: the artist too','parked'],['Next pressed (and the ring on it)','asked',1],['Next pressed, song not loaded yet','loading'],['Mixing','mixing'],['New song, 4 s','fresh'],['Choosing: turn','choosing',1],['Choosing: one turn back','open',1],['No next song yet','none'],['Paused','paused']];
  await save(`9-every-strip-${t}`,page(rows.map(([l,k,r],i)=>{const x=i%2?690:70,y=66+Math.floor(i/2)*128;return `<div style="position:absolute;left:${x}px;top:${y-32}px;font-size:19px;font-weight:600;color:${c.sec}">${l}</div>`+strip(k,'orbit',c,{...G.orbit,x,y:y+4},r)}).join(''),null,`background:${bg}`))}
 // Back from the Auto DJ page: three moments.
 const pg=b64(repo+'/docs/design/dj/built/orbit-driving-night.png','image/png'),hm=b64(`${base}/idle-orbit-night.png`,'image/png'),c=C.night,g=G.orbit;
 const f=(i,l,inner)=>`<div style="position:absolute;left:${25+i*415}px;top:240px;width:400px;height:225px;overflow:hidden;border-radius:10px"><div style="width:1280px;height:720px;position:relative;transform:scale(.3125);transform-origin:0 0">${inner}</div></div><div style="position:absolute;left:${25+i*415}px;top:480px;width:400px;font-size:24px;line-height:30px;font-weight:600;color:${c.text}">${l}</div>`;
 const im=(s,st='')=>`<img src="${s}" style="position:absolute;left:0;top:0;${st}">`;
 await save('10-back-docks-night',page(`<div style="position:absolute;left:25px;top:150px;font-size:36px;font-weight:800;color:${c.text}">Back moves Auto DJ up</div>`+
  f(0,'1. The Auto DJ page. Back.',im(pg))+
  f(1,'2. It shrinks up to the strip’s place (0.3 s). The map is back at once.',im(hm)+im(pg,'opacity:.75;clip-path:inset(230px 240px 45px 275px round 60px);transform-origin:1036px 92px;transform:scale(.42)'))+
  f(2,'3. The strip shows the next song for 4 s, then closes to the button.',im(hm)+strip('docked','orbit',c,g)),null,'background:#0B1318'));
 await b.close()})();
