(function(){
  if(location.origin!=='https://jw.ahnu.edu.cn')return '';
  const docs=[];
  let passwordForm=false;
  function visible(n){
    if(!n.getClientRects().length)return false;
    const s=n.ownerDocument.defaultView.getComputedStyle(n);
    return s.visibility!=='hidden' && s.visibility!=='collapse';
  }
  function scan(doc,depth){
    if(depth>4 || docs.length>24)return;
    try{
      if(!doc || doc.location.origin!==location.origin || !doc.body)return;
      if(Array.from(doc.querySelectorAll('input[type=password]')).some(visible)){
        passwordForm=true;
        return;
      }else{
        const value=doc.body.innerText || '';
        if(value && value.length<=250000){
          const selected=Array.from(doc.querySelectorAll('select')).filter(visible)
            .map(s=>s.options[s.selectedIndex]).filter(Boolean).map(o=>o.text.trim())
            .filter(s=>/^20\d\d-20\d\d-[12]$/.test(s));
          docs.push({value,selected});
        }
      }
      for(const f of doc.querySelectorAll('iframe,frame')){
        try{if(visible(f))scan(f.contentDocument,depth+1)}catch(e){}
      }
    }catch(e){}
  }
  scan(document,0);
  if(passwordForm)return '';
  // Match only the student banner above the course list. IDs are never returned.
  const people=new Set();
  function readBanner(lines){
    for(const line of lines.slice(0,24)){
      if(/授课教师|课程代码|总学分|总课时|已安排课时/.test(line))break;
      const banner=line.match(/^(?:学生姓名|姓名)\s*[: ]\s*([\u3400-\u9fff·]{2,12})(?=\s|$|\()/)
        ||line.match(/^([\u3400-\u9fff·]{2,12})\s*\(\s*\d{9,14}\s*\)(?=\s|$|大课表|返回)/)
        ||line.match(/^(?:您好|你好)[!, ]*([\u3400-\u9fff·]{2,12}?)\s*同学[! ]*$/);
      if(banner&&!/^(学生|同学|老师|姓名|示例|用户|管理员)$/.test(banner[1]))people.add(banner[1]);
    }
  }
  let text='',monday='',fallback='',localStart='';
  for(const {value:raw,selected} of docs) {
    const t=raw.normalize('NFKC').replace(/\r/g,'');
    const d=t.match(/起始日期\s*:?\s*(20\d\d)\s*-\s*(\d{1,2})\s*-\s*(\d{1,2})/);
    const start=d?d[1]+'-'+d[2].padStart(2,'0')+'-'+d[3].padStart(2,'0'):'';
    if(start){monday=start;readBanner(t.split(/\n/).map(x=>x.trim()).filter(Boolean));}
    if(/总课时/.test(t) && (/授课教师/.test(t)||/已安排课时/.test(t))){
      const lines=t.split(/\n/).map(s=>s.trim()).filter(Boolean);
      const i=lines.findIndex(s=>/^(?:课程(?:代码|编号)[: ]*)?\d{8}(?!\d)/.test(s));
      if(i>0){
        let j=i-1;
        while(j>0 && /^(?:(?:课程)?(?:标签|标记)\s*:\s*)?(?:(?:\((?:重修|免听)(?:[\s/、,·]*(?:重修|免听))*\)|\[(?:重修|免听)(?:[\s/、,·]*(?:重修|免听))*\]|【(?:重修|免听)(?:[\s/、,·]*(?:重修|免听))*】|重修|免听)[\s/、,·]*)+$/.test(lines[j]))j--;
        readBanner(lines.slice(0,j));
        const part=lines.slice(j).join('\n');
        if(part.length>text.length && part.length<=200000){
            text=part;localStart=start;
            const options=new Set(selected.length?selected:lines.filter(s=>/^20\d\d-20\d\d-[12]$/.test(s)));
            fallback=options.size===1?(options.has("2026-2027-1")?"2026-08-31":options.has("2026-2027-2")?"2027-02-22":""):"";
          }
      }
    }
  }
  // A time printed on the grid can reflect only one season. Resolve periods for each date in Java.
  if(!text&&!monday)return '';
  // A different tab can still show the previous semester's grid.
  const result={text,monday:localStart||fallback||monday,explicitMonday:!!(localStart||(!fallback&&monday))};
  if(new Set([localStart,fallback,monday].filter(Boolean)).size>1)result.reviewDate=true;
  if(people.size===1)result.student=[...people][0];
  return JSON.stringify(result);
})()
