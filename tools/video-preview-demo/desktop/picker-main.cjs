'use strict';
const {BrowserWindow,Menu,screen,ipcMain}=require('electron');
const fs=require('node:fs/promises'), path=require('node:path'), {randomUUID}=require('node:crypto');
const wire='/tmp/picker-rpc',page='/preview/picker.html',state='/preview/picker-project.json';
const roots=JSON.parse(process.env.PICKER_ROOTS||'[]');
const allowed=p=>typeof p==='string' && path.isAbsolute(p) && p===path.normalize(p) &&
  roots.some(r=>p===r || p.startsWith(r+'/'));
let current=null,busy=false,closed=false;
async function entry(item){
  if(!item || !allowed(item.path) || await fs.realpath(item.path)!==item.path)throw Error('所选位置不可用，请重新选择。');
  const s=await fs.stat(item.path);
  if(!(item.kind==='folder' && s.isDirectory() || item.kind==='file' && s.isFile()))throw Error('所选文件或文件夹已经改变。');
  return {path:item.path,name:path.basename(item.path),kind:item.kind};
}
async function call(op,fields={}){
  const id=randomUUID(),response=path.join(wire,id+'.json'),tmp=path.join(wire,id+'.tmp');
  await fs.writeFile(tmp,JSON.stringify({v:1,id,op,...fields}),{flag:'wx',mode:0o600});
  await fs.rename(tmp,path.join(wire,'request.json'));
  // inotify is restricted on some phone kernels; check only while the chooser is open.
  while(!closed){
    let raw;
    try{const st=await fs.stat(response);if(st.size>256*1024)throw Error('选择结果过大');raw=await fs.readFile(response,'utf8');}
    catch(e){if(e.code!=='ENOENT')throw e;await new Promise(r=>setTimeout(r,130));continue;}
    await fs.unlink(response);
    const result=JSON.parse(raw);
    if(result.v!==1 || result.id!==id)throw Error('选择请求不匹配');
    if(result.error)throw Error(String(result.error));
    return result;
  }
  throw Error('窗口已关闭');
}
async function pick(op){
  const result=await call(op,{start:current?.path||''});
  if(result.canceled===true)return {canceled:true,items:[]};
  if(result.canceled!==false || !Array.isArray(result.items) || !result.items.length || result.items.length>64)
    throw Error('未收到有效的选择结果');
  const items=await Promise.all(result.items.map(entry));
  if(op==='project'){
    if(items.length!==1 || items[0].kind!=='folder')throw Error('项目需要一个文件夹');
    await fs.access(items[0].path,fs.constants.R_OK|fs.constants.W_OK|fs.constants.X_OK);
    await fs.writeFile(state+'.tmp',JSON.stringify(items[0]),{mode:0o600});await fs.rename(state+'.tmp',state);
    current=items[0];
  }
  return {canceled:false,items};
}
async function verify(){
  if(!current)throw Error('请先添加项目文件夹');
  await entry(current);
  const nonce=randomUUID(),name='Codex-Demo-'+nonce+'.txt',file=path.join(current.path,name);
  await fs.writeFile(file,'Codex Demo\n'+nonce+'\n',{flag:'wx',mode:0o600});
  const result=await call('verify',{path:file,nonce});
  if(result.verified!==true)throw Error('Android 未确认原文件');
  return name;
}
exports.open=async function(){
  if(!Array.isArray(roots) || !roots.length)throw Error('没有可用的项目位置');
  try{current=await entry(JSON.parse(await fs.readFile(state,'utf8')));if(current.kind!=='folder')current=null;}catch(_){current=null;}
  Menu.setApplicationMenu(null);
  const win=new BrowserWindow({...screen.getPrimaryDisplay().bounds,frame:false,backgroundColor:'#11221d',title:'项目与聊天引用',
    webPreferences:{contextIsolation:true,nodeIntegration:false,sandbox:true,preload:path.join(__dirname,'picker-preload.cjs')}});
  win.webContents.setWindowOpenHandler(()=>({action:'deny'}));
  win.webContents.on('will-navigate',(e,url)=>{if(url!=='file://'+page)e.preventDefault();});
  for(const op of ['current','project','refs','verify']){
    ipcMain.handle('picker-demo:'+op,async(event)=>{
      if(event.sender!==win.webContents || win.webContents.getURL()!=='file://'+page)throw Error('无效的页面');
      if(op==='current')return current;
      if(busy)throw Error('请先完成当前选择');busy=true;
      try{return op==='verify'?await verify():await pick(op);}finally{busy=false;}
    });
  }
  win.on('closed',()=>{closed=true;for(const op of ['current','project','refs','verify'])ipcMain.removeHandler('picker-demo:'+op);});
  screen.on('display-metrics-changed',()=>{if(!win.isDestroyed())win.setBounds(screen.getPrimaryDisplay().bounds);});
  await win.loadFile(page);win.show();
  if(!await win.webContents.executeJavaScript("typeof window.pickerDemo?.project==='function' && !!document.getElementById('project')"))
    throw Error('文件选择测试页面未就绪');
  await fs.writeFile('/preview/ready','ready\n');return win;
};
