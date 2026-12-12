'use strict';
const {contextBridge,ipcRenderer}=require('electron');
contextBridge.exposeInMainWorld('pickerDemo',Object.freeze({
  current:()=>ipcRenderer.invoke('picker-demo:current'),
  project:()=>ipcRenderer.invoke('picker-demo:project'),
  refs:()=>ipcRenderer.invoke('picker-demo:refs'),
  verify:()=>ipcRenderer.invoke('picker-demo:verify')
}));
