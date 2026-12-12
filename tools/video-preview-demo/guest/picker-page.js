'use strict';
const el=id=>document.getElementById(id), selected=new Map();
let project=null,waiting=false;
function note(text,error=false){el('feedback').textContent=text;el('feedback').classList.toggle('bad',error);}
function showMenu(open){el('menu').hidden=!open;el('plus').setAttribute('aria-expanded',String(open));}
function showProject(item){
  project=item;el('projectName').textContent=item?item.name:'尚未添加文件夹';el('projectPath').textContent=item?.path||'';
  el('verify').hidden=el('writeHint').hidden=!item;
}
function showRefs(){
  el('refs').replaceChildren();
  for(const item of selected.values()){
    const label=project && item.path.startsWith(project.path+'/')?item.path.slice(project.path.length+1):item.path;
    const chip=document.createElement('button');chip.className='chip';chip.title=item.path;chip.dataset.kind=item.kind;chip.dataset.path=item.path;
    const kind=document.createElement('span');kind.textContent=item.kind==='folder'?'文件夹':'文件';
    chip.append(kind,document.createTextNode(label+'  ×'));chip.setAttribute('aria-label','移除引用 '+label);
    chip.onclick=()=>{selected.delete(item.path);showRefs();};el('refs').append(chip);
  }
  el('refCount').textContent=selected.size?'已引用 '+selected.size+' 项':'尚无引用';
}
async function run(fn){
  if(waiting)return;waiting=true;
  for(const id of ['project','verify','plus','pickRefs'])el(id).disabled=true;
  try{await fn();}catch(e){note(e.message||String(e),true);}
  finally{waiting=false;for(const id of ['project','verify','plus','pickRefs'])el(id).disabled=false;}
}
el('project').onclick=()=>run(async()=>{
  const r=await window.pickerDemo.project();if(r.canceled){note('已取消，项目保持原样。');return;}
  showProject(r.items[0]);showRefs();note('已打开项目：'+project.name);
});
el('verify').onclick=()=>run(async()=>{const name=await window.pickerDemo.verify();note('Android 已从项目原目录读回：'+name);});
el('plus').onclick=()=>showMenu(el('menu').hidden);
el('pickRefs').onclick=()=>run(async()=>{
  showMenu(false);const r=await window.pickerDemo.refs();
  if(r.canceled){note('已取消，草稿和引用已保留。');return;}
  for(const item of r.items)selected.set(item.path,item);
  showRefs();note('已返回草稿。');
});
window.pickerDemo.current().then(showProject).catch(e=>note(e.message,true));
