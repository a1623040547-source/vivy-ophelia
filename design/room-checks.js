const choices=get('sources').querySelectorAll('[data-action=preview]')
for(const n of [0,1,0]){
 choices[n].click()
 const rich=()=>get('preview').querySelector('#answer strong')?.textContent
 check(n===0?rich()==='out of practice':!rich(),'selected emphasis '+n)
 get('preview').querySelector('[data-action=save]').click()
 const saved=get('saved').querySelector('blockquote')
 check(saved.innerHTML===get('preview').querySelector('#answer').innerHTML,'saved rich content '+n)
 check(saved.textContent===choices[n].querySelector('small').textContent,'saved identity '+n)
 if(!n)check(saved.querySelector('strong')?.textContent==='out of practice','saved emphasis')
}
choices[1].click()
check(!!get('saved').querySelector('strong'),'preview cannot mutate stored content')
for(const id of ['waiting','installing','checking','cancelled','installFailed','verified']){
 const s=get(id)
 check(s?.querySelector('[role=status]')&&s.querySelector('.draft')&&!s.querySelector('.copy'),id+' inline receipt')
 if(!s)continue
 check(!s.textContent.includes('Reply unavailable')&&!s.querySelector('article button'),id+' no simulated action')
 check((id==='verified')===s.textContent.includes('checks passed'),id+' evidence')
 check(s.querySelector('[role=status]').getBoundingClientRect().bottom<=s.querySelector('.draft').getBoundingClientRect().top,id+' draft clear')
}
