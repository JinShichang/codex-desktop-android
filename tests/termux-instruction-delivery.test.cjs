const test=require('node:test');
const fs=require('node:fs/promises');
const path=require('node:path');
const http=require('node:http');
const readline=require('node:readline');
const {spawn}=require('node:child_process');
const zlib=require('node:zlib');
const assert=require('node:assert/strict');
const {termuxRequestParams}=require('../tools/runtime/codex-workspace-provider.cjs');

test('native model requests receive Termux context in new, resumed, forked and child sessions',
  { skip: !process.env.CODEX_INSTRUCTION_TEST_CLI, timeout: 120000 }, async()=>{
  const temporaryRoot=path.resolve(__dirname,'../work/instruction-delivery-tests');
  await fs.mkdir(temporaryRoot,{recursive:true});
  const base=await fs.mkdtemp(path.join(temporaryRoot,'fixture-'));
  const fixtureHome=path.join(base,'home');await fs.mkdir(fixtureHome);
  const captured=[];
  const server=http.createServer(async(req,res)=>{
    const buffers=[];for await(const b of req)buffers.push(b);
    let data=Buffer.concat(buffers);
    if(req.headers['content-encoding']==='gzip')data=zlib.gunzipSync(data);
    if(!req.url.endsWith('/responses')){res.writeHead(404);res.end('{}');return;}
    const request=JSON.parse(data);captured.push(request);
    const id='resp_fixture_'+captured.length;
    const lastUser=request.input.findLast(i=>i.role==='user');
    const userText=JSON.stringify(lastUser?.content);
    const alreadyCalled=request.input.slice(request.input.lastIndexOf(lastUser)+1).some(i=>i.type==='function_call_output');
    const isChild=request.input.findLastIndex(i=>i.type==='agent_message')>request.input.lastIndexOf(lastUser);
    const spawnMode=isChild?null:userText?.includes('PARENT_CHILD_NONE_PROBE')?'none':userText?.includes('PARENT_CHILD_ALL_PROBE')?'all':null;
    const item=spawnMode&&!alreadyCalled?{id:'fc_'+id,type:'function_call',call_id:'call_'+id,name:'spawn_agent',namespace:'collaboration',arguments:JSON.stringify({task_name:'runtime_'+spawnMode,fork_turns:spawnMode,message:'CHILD_'+spawnMode.toUpperCase()+'_PROBE'})}:{id:'msg_'+id,type:'message',role:'assistant',status:'completed',content:[{type:'output_text',text:'Fixture completed.',annotations:[]}]};
    res.writeHead(200,{'Content-Type':'text/event-stream','Cache-Control':'no-cache'});
    const event=(type,value)=>res.write('event: '+type+'\ndata: '+JSON.stringify({type,...value})+'\n\n');
    event('response.created',{response:{id,status:'in_progress',model:request.model,output:[]}});
    event('response.output_item.added',{output_index:0,item:item.type==='message'?{...item,status:'in_progress',content:[]}:item});
    if(item.type==='message'){
      event('response.content_part.added',{item_id:item.id,output_index:0,content_index:0,part:{type:'output_text',text:'',annotations:[]}});
      event('response.output_text.delta',{item_id:item.id,output_index:0,content_index:0,delta:'Fixture completed.'});
      event('response.output_text.done',{item_id:item.id,output_index:0,content_index:0,text:'Fixture completed.'});
    }
    event('response.output_item.done',{output_index:0,item});
    event('response.completed',{response:{id,status:'completed',model:request.model,output:[item],usage:{input_tokens:10,output_tokens:3,total_tokens:13,input_tokens_details:{cached_tokens:0},output_tokens_details:{reasoning_tokens:0}}}});
    res.end();
  });
  await new Promise(r=>server.listen(0,'127.0.0.1',r));
  const port=server.address().port;
  await fs.writeFile(path.join(fixtureHome,'config.toml'),`model = "gpt-6.1-sol"\nmodel_provider = "fixture"\n[model_providers.fixture]\nname = "Local regression fixture"\nbase_url = "http://127.0.0.1:${port}/v1"\nwire_api = "responses"\nrequires_openai_auth = false\nsupports_websockets = false\n`);
  const cliExecutable=process.env.CODEX_INSTRUCTION_TEST_CLI;
  const command=cliExecutable.endsWith('.js')?[process.execPath,[cliExecutable,'app-server']]:[cliExecutable,['app-server']];
  const pending=new Map(),notifications=[];let seq=0,child,stderr='';
  async function launch(){
    child=spawn(command[0],command[1],{cwd:base,env:{...process.env,CODEX_HOME:fixtureHome},windowsHide:true,stdio:['pipe','pipe','pipe']});
    child.stderr.on('data',b=>{stderr=(stderr+b.toString()).slice(-6000);});
    readline.createInterface({input:child.stdout}).on('line',line=>{
      let data;try{data=JSON.parse(line);}catch{return;}
      if(data.id!==undefined){const p=pending.get(data.id);if(p){pending.delete(data.id);data.error?p.reject(Error(JSON.stringify(data.error))):p.resolve(data.result);}}
      else notifications.push(data);
    });
    await call('initialize',{clientInfo:{name:'codex_android_delivery_fixture',title:'Local instruction regression',version:'1'},capabilities:{experimentalApi:true}});
    child.stdin.write(JSON.stringify({method:'initialized'})+'\n');
  }
  function call(method,params){return new Promise((resolve,reject)=>{const id=++seq;const timer=setTimeout(()=>{pending.delete(id);reject(Error('Timeout: '+method+' '+stderr));},30000);pending.set(id,{resolve:v=>{clearTimeout(timer);resolve(v);},reject:e=>{clearTimeout(timer);reject(e);}});child.stdin.write(JSON.stringify({id,method,params})+'\n');});}
  async function stop(){if(!child)return;const processToStop=child;child=null;processToStop.stdin.end();let timer;try{await Promise.race([new Promise(r=>processToStop.once('exit',r)),new Promise(r=>{timer=setTimeout(()=>{processToStop.kill();r();},3000);})]);}finally{clearTimeout(timer);}}
  const env={CODEX_TERMUX:'1',CODEX_TERMUX_PREFIX:'/data/data/com.ai.codex/env/usr'};
  const results=[];
  async function turn(threadId,label){
    const before=captured.length;
    const result=await call('turn/start',termuxRequestParams('turn/start',{threadId,input:[{type:'text',text:'Local fixture '+label}],approvalPolicy:'never',additionalContext:{fixture_context:{kind:'application',value:'Preserve this existing application context'}}},{kind:'local'},env));
    const deadline=Date.now()+30000;
    while(!notifications.some(n=>n.method==='turn/completed'&&n.params?.turn?.id===result.turn.id)){
      if(Date.now()>deadline)throw Error('Turn did not complete '+label+' '+stderr);
      await new Promise(r=>setTimeout(r,30));
    }
    assert.equal(captured.length,before+1);
    const input=captured.at(-1).input;
    const developer=input.filter(i=>i.role==='developer').map(i=>JSON.stringify(i.content)).join('\n');
    assert.match(developer,/codex_android_termux_environment/);
    assert.ok(developer.includes('Desktop '),label+' lost desktop instructions');
    assert.ok(developer.includes('Preserve this existing application context'));
    results.push({label,threadId,developerContainsEnvironment:true,developerContainsDesktopInstructions:true,otherApplicationContextPreserved:true});
  }
  async function verifyChild(threadId,mode){
    const before=captured.length;
    const label='PARENT_CHILD_'+mode.toUpperCase()+'_PROBE';
    const result=await call('turn/start',termuxRequestParams('turn/start',{threadId,input:[{type:'text',text:label}],approvalPolicy:'never',additionalContext:{fixture_context:{kind:'application',value:'Preserve this existing application context'}}},{kind:'local'},env));
    const deadline=Date.now()+20000;
    while(!notifications.some(n=>n.method==='turn/completed'&&n.params?.turn?.id===result.turn.id)){
      if(Date.now()>deadline)throw Error('Child parent turn timed out '+stderr);
      await new Promise(r=>setTimeout(r,30));
    }
    let childRequest;
    while(!childRequest&&Date.now()<deadline){
      childRequest=captured.slice(before).find(r=>JSON.stringify(r.input.findLast(i=>i.type==='agent_message'))?.includes('CHILD_'+mode.toUpperCase()+'_PROBE'));
      if(!childRequest)await new Promise(r=>setTimeout(r,30));
    }
    assert.ok(childRequest,'No '+mode+' child request observed');
    const developer=childRequest.input.filter(i=>i.role==='developer').map(i=>JSON.stringify(i.content)).join('\n');
    assert.match(developer,/codex_android_termux_environment/,'Child '+mode+' lost environment');
    results.push({label:'child-'+mode,parent:threadId,developerContainsEnvironment:true});
  }
  try{
    await launch();
    const start=await call('thread/start',termuxRequestParams('thread/start',{cwd:base,model:'gpt-6.1-sol',modelProvider:'fixture',approvalPolicy:'never',sandbox:'danger-full-access',developerInstructions:'Desktop start instructions'}, {kind:'local'},env));
    await turn(start.thread.id,'start');
    const legacy=await call('thread/start',{cwd:base,model:'gpt-6.1-sol',modelProvider:'fixture',approvalPolicy:'never',sandbox:'danger-full-access',developerInstructions:'Desktop legacy instructions'});
    // Seed an old conversation with no runtime section, as in the affected APK.
    const seed=await call('turn/start',{threadId:legacy.thread.id,input:[{type:'text',text:'Legacy fixture seed'}],approvalPolicy:'never'});
    const seedDeadline=Date.now()+10000;
    while(!notifications.some(n=>n.method==='turn/completed'&&n.params?.turn?.id===seed.turn.id)){
      if(Date.now()>seedDeadline)throw Error('Legacy seed timed out');
      await new Promise(r=>setTimeout(r,20));
    }
    await stop();await launch();
    await call('thread/resume',termuxRequestParams('thread/resume',{threadId:legacy.thread.id,developerInstructions:'Desktop resume instructions'}, {kind:'local'},env));
    await turn(legacy.thread.id,'resume');
    const fork=await call('thread/fork',termuxRequestParams('thread/fork',{threadId:legacy.thread.id,developerInstructions:'Desktop fork instructions'}, {kind:'local'},env));
    await turn(fork.thread.id,'fork');
    await verifyChild(legacy.thread.id,'none');
    await verifyChild(legacy.thread.id,'all');
    assert.equal(results.length,5);
  }finally{
    await stop();await new Promise(r=>server.close(r));
    const realBase=await fs.realpath(base);
    const realRoot=await fs.realpath(temporaryRoot);
    const repositoryRoot=await fs.realpath(path.resolve(__dirname,'..'));
    assert.ok(realBase.startsWith(realRoot+path.sep)&&realBase.startsWith(repositoryRoot+path.sep));
    await fs.rm(realBase,{recursive:true,force:true});
  }
});
