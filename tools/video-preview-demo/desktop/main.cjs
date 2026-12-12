'use strict';
const { app, BrowserWindow, Menu, screen } = require('electron');
const fs = require('node:fs');
const path = require('node:path');
const session = '/preview';
const filename = process.env.PREVIEW_MEDIA;
const mode = process.env.PREVIEW_MODE;
let window;
let timer;
let sampling = false;
const decoder = {};
const browser = { electron: process.versions.electron, chromium: process.versions.chrome };
console.log('Video preview demo engine',browser.electron,browser.chromium);

function fail(reason) {
  fs.writeFileSync(path.join(session, 'error.txt'),String(reason).slice(0, 500));
  app.exit(1);
}
async function sample(contents) {
  if (sampling || contents.isDestroyed()) return;
  sampling = true;
  try {
    const values = [decoder.kVideoDecoderName || '', decoder.kIsPlatformVideoDecoder];
    const expression = 'window.previewSetDecoder(...'+JSON.stringify(values)+');window.previewStats()';
    const frames = await contents.executeJavaScript(expression);
    fs.writeFileSync(path.join(session,'playback.tmp'),JSON.stringify({mode,profile:process.env.PREVIEW_VIDEO_PROFILE,browser,media:decoder,frames}));
    fs.renameSync(path.join(session,'playback.tmp'),path.join(session,'playback.json'));
  } catch (e) { console.error('Preview sampling:', e.message); }
  finally { sampling = false; }
}
app.on('window-all-closed', () => app.quit());
app.on('before-quit', () => { if (timer) clearInterval(timer); });
app.whenReady().then(async () => {
  if(mode==='bench') {
    const ui=filename==='va-ui'||filename==='egl-ui';
    Menu.setApplicationMenu(null);
    window=new BrowserWindow({...screen.getPrimaryDisplay().bounds,frame:false,show:true,backgroundColor:'#181818',
      webPreferences:{nodeIntegration:false,contextIsolation:true,sandbox:true,backgroundThrottling:false}});
    const web=window.webContents;
    web.setWindowOpenHandler(()=>({action:'deny'}));
    web.on('will-navigate',e=>e.preventDefault());
    web.on('render-process-gone',(_,d)=>fail(d.reason));
    screen.on('display-metrics-changed',()=>{if(!window.isDestroyed())window.setBounds(screen.getPrimaryDisplay().bounds);});
    await window.loadFile(ui?'/preview/ui-bench.html':'/preview/bench.html',{query:{profile:filename}});
    if(!await web.executeJavaScript("typeof window."+(ui?'runUiBench':'runBench')+"==='function'"))throw Error('测试页面未就绪');
    await new Promise(resolve=>setTimeout(resolve,1500));
    const gpuInfo={profile:filename,browser};
    const captureGpuInfo=async phase=>{
      const snapshot={capturedAtUnixMs:Date.now()};
      let timeout;
      try {
        snapshot.info=await Promise.race([app.getGPUInfo('complete'),
          new Promise((_,reject)=>{timeout=setTimeout(()=>reject(Error('GPU info timed out')),3000);})]);
      } catch(e) { snapshot.infoError=String(e); }
      finally { clearTimeout(timeout); }
      try { snapshot.features=app.getGPUFeatureStatus(); }
      catch(e) { snapshot.featuresError=String(e); }
      gpuInfo[phase]=snapshot;
      try {
        fs.writeFileSync('/preview/gpu-info.tmp',JSON.stringify(gpuInfo));
        fs.renameSync('/preview/gpu-info.tmp','/preview/gpu-info.json');
      } catch(e) { console.error('GPU diagnostics:',e.message); }
      return snapshot;
    };
    const before=await captureGpuInfo('before'),info=before.info||{};
    const report={profile:filename,browser,renderer:info.auxAttributes?.glRenderer,devices:info.gpuDevice,
      features:before.features||{},size:await web.executeJavaScript('[innerWidth,innerHeight,devicePixelRatio]'),results:[]};
    if(ui)try{report.styleSources=JSON.parse(fs.readFileSync('/preview/ui-source.json','utf8'));}
    catch(e){report.styleSourcesError=String(e);}
    let metricsReady=false;
    if(ui)try{web.debugger.attach('1.3');await web.debugger.sendCommand('Performance.enable');metricsReady=true;}
    catch(e){report.performanceError=String(e);}
    const performanceMetrics=async()=>{
      if(!metricsReady)return null;
      try{return Object.fromEntries((await web.debugger.sendCommand('Performance.getMetrics')).metrics.map(m=>[m.name,m.value]));}
      catch(e){report.performanceError=String(e);metricsReady=false;return null;}
    };
    const save=()=>{fs.writeFileSync('/preview/bench.tmp',JSON.stringify(report));fs.renameSync('/preview/bench.tmp','/preview/bench.json');};
    if(process.env.PREVIEW_COMPANION==='1') {
      report.webgl=await web.executeJavaScript(`(()=>{const gl=document.createElement("canvas").getContext("webgl");
        const ext=gl?.getExtension("WEBGL_debug_renderer_info");return ext?gl.getParameter(ext.UNMASKED_RENDERER_WEBGL):null})()`);
      report.companion=true;
      save();fs.writeFileSync('/preview/ui-ready','ready\n');
      return;
    }
    save();fs.writeFileSync('/preview/ready','ready\n');
    const wait=ms=>new Promise(r=>setTimeout(r,ms));
    await wait(1100);
    const steady=filename==='egl-steady'||filename==='egl-copy-steady';
    for (const test of ui?['scroll','scroll-opaque','side-width','side-local','side-overlay']:steady?['scroll']:['simple','scroll','solid','side','overlay']) {
      if(window.isDestroyed())return;
      const metricsBefore=await performanceMetrics();
      const result=await web.executeJavaScript('window.'+(ui?'runUiBench':'runBench')+'('+JSON.stringify(test)+','+(ui?12000:steady?30000:4200)+')');
      const metricsAfter=await performanceMetrics();
      if(metricsBefore&&metricsAfter){
        result.performance={scope:'mode setup, active window and restore',durationUnit:'ms'};
        for(const name of ['LayoutDuration','RecalcStyleDuration','ScriptDuration','TaskDuration'])
          if(name in metricsAfter&&name in metricsBefore)result.performance[name+'Ms']=+(1000*(metricsAfter[name]-metricsBefore[name])).toFixed(3);
        for(const name of ['LayoutCount','RecalcStyleCount'])
          if(name in metricsAfter&&name in metricsBefore)result.performance[name]=metricsAfter[name]-metricsBefore[name];
        for(const name of ['Nodes','JSHeapUsedSize'])if(name in metricsAfter)result.performance[name]=metricsAfter[name];
      }
      report.results.push(result);
      save();await wait(500);
    }
    const after=await captureGpuInfo('after'),final=after.info||{};
    report.renderer=final.auxAttributes?.glRenderer;
    report.features=after.features||report.features;
    report.devices=final.gpuDevice||report.devices;
    report.webgl=await web.executeJavaScript(`(()=>{const gl=document.createElement("canvas").getContext("webgl");
      const ext=gl?.getExtension("WEBGL_debug_renderer_info");return ext?gl.getParameter(ext.UNMASKED_RENDERER_WEBGL):null})()`);
    report.complete=true;save();
    await web.executeJavaScript('window.benchDone()');
    return;
  }
  if(mode==='picker') {
    window=await require('./picker-main.cjs').open();
    return;
  }
  if (!/^input\.[a-z0-9]{1,8}$/.test(filename || '') || !['va','baseline'].includes(mode)) throw Error('无效的视频选择');
  Menu.setApplicationMenu(null);
  window = new BrowserWindow({ ...screen.getPrimaryDisplay().bounds,frame:false,show:true,backgroundColor:'#151719',title:'视频解码测试',
    webPreferences:{nodeIntegration:false,contextIsolation:true,sandbox:true,backgroundThrottling:false} });
  const contents = window.webContents;
  contents.setWindowOpenHandler(() => ({action:'deny'}));
  contents.on('will-navigate', (e,url) => {if(!url.startsWith('file:///preview/player.html?'))e.preventDefault();});
  screen.on('display-metrics-changed',()=>{if(!window.isDestroyed())window.setBounds(screen.getPrimaryDisplay().bounds);});
  contents.on('render-process-gone', (_e,detail) => fail('播放器进程退出：'+detail.reason));
  try {
    contents.debugger.attach('1.3');
    contents.debugger.on('message',(_e,method,params) => {
      if (method !== 'Media.playerPropertiesChanged') return;
      for (const {name,value} of params.properties) {
        if (['kVideoDecoderName','kIsPlatformVideoDecoder','kVideoDecoderConfig'].includes(name)) decoder[name] = value;
      }
    });
    contents.debugger.sendCommand('Media.enable').catch(e=>console.error('Decoder diagnostics:',e.message));
  } catch (e) { console.error('Decoder diagnostics:', e.message); }
  await window.loadFile('/preview/player.html', {query:{file:filename,mode}});
  window.show();
  const ready = await contents.executeJavaScript("typeof window.previewStats === 'function'");
  if (!ready) throw Error('预览页面没有加载');
  fs.writeFileSync(path.join(session,'ready'),'ready\n');
  contents.executeJavaScript("document.querySelector('video').play().catch(e=>console.warn('Playback:',e.message)); void 0",true)
    .catch(e=>console.error('Playback:',e.message));
  sample(contents);
  timer = setInterval(() => sample(contents), 1000);
}).catch(fail);
