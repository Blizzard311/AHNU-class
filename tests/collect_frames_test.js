// Execute the production collector with controlled same-origin frames.
// The fixtures expose the same DOM properties as collect.js; no network or browser profile.
const fs=require('node:fs'),vm=require('node:vm'),assert=require('node:assert/strict');
const script=fs.readFileSync(require('node:path').join(__dirname,'../app/src/main/assets/collect.js'),'utf8');
const origin='https://jw.ahnu.edu.cn';
const course='示例课\n12345678\n总课时(2)已安排课时(2)\n授课教师: 示例教师\n1,3周 周一 第一节 示例校区 示例教室 示例教师';
function document(value,term='',children=[],options={}){
    const d={location:{origin:options.origin||origin},body:{innerText:value},
        defaultView:{getComputedStyle:n=>({visibility:n.invisible?'hidden':'visible'})}};
    const visible=x=>Object.assign(x,{ownerDocument:d,getClientRects:()=>[{}]});
    d.querySelectorAll=selector=>selector==='select'?(term?[visible({selectedIndex:0,options:[{text:term}]})]:[]):
        selector==='iframe,frame'?children.map(f=>visible({contentDocument:f.doc,invisible:f.invisible})):
        options.password?[visible({})]:[];
    return d;
}
const frame=doc=>({doc});
const collect = doc => vm.runInNewContext(script,{location:{origin},document:doc});
const result=doc=>JSON.parse(collect(doc));
const list=document(course);
const FALL='2026-08-31',SPRING='2027-02-22';
let n=0;function check(ok){assert.ok(ok,'frame assertion '+(n+1));n++;}
let x=result(document('我的课表','2026-2027-2',[frame(list)]));
check(x.text===course&&x.monday===SPRING&&!x.explicitMonday&&!x.reviewDate);
x=result(document('','2026-2027-2',[frame(list)]));
check(x.monday===SPRING&&!x.reviewDate);
x=result(document('','',[frame(list)]));
check(x.text===course&&x.monday===''&&!x.explicitMonday);
x=result(document('起始日期 2026-8-31','2026-2027-2',[frame(list)]));
check(x.reviewDate&&x.monday===SPRING);
x=result(document('起始日期 2027-2-22','',[frame(list)]));
check(x.monday===SPRING&&x.explicitMonday&&!x.reviewDate);
x=result(document('','2026-2027-1',[frame(document(course,'2026-2027-2'))]));
check(x.monday===SPRING&&x.reviewDate);
x=result(document('','2027-2028-1',[frame(list)]));
check(x.monday===''&&x.reviewDate);
x=result(document('起始日期 2026-8-31','2027-2028-1',[frame(list)]));
check(x.monday===FALL&&x.reviewDate);
x=result(document('','2026-2027-2',[frame(list),{doc:document('起始日期 2026-8-31'),invisible:true}]));
check(x.monday===SPRING&&!x.reviewDate);
x=result(document('','2026-2027-2',[frame(list),frame(document('起始日期 2026-8-31','',[],{origin:'https://example.invalid'}))]));
check(x.monday===SPRING&&!x.reviewDate);
check(collect(document('','2026-2027-2',[frame(list),frame(document('','',[],{password:true}))]))==='');
x=result(document('起始日期 2027-2-22\n起始日期 2026-8-31\n'+course));
check(x.reviewDate);
x=result(document('我的课表','2027-2028-1'));
check(x.reviewDate&&!x.text&&!x.monday);
x=result(document('起始日期 2027-2-22\n起始日期 2026-8-31'));
check(x.reviewDate&&!x.text&&!x.monday);
check(collect(document('我的课表'))==='');
console.log('Collector frame checks passed: '+n);
