const test = require('node:test');
const assert = require('node:assert/strict');
const vm = require('node:vm');
const fs = require('node:fs');
const path = require('node:path');
const script = fs.readFileSync(path.join(__dirname, '../app/src/main/assets/android-debug.js'), 'utf8');
function setup(fetch = async () => ({ok:true, status:200, url:'https://cinejoy.pk/test'})) {
  const events = {}, messages = [];
  const w = {CineJoyDebug:{postMessage:s => messages.push(JSON.parse(s))},fetch};w.top=w;
  const context=vm.createContext({window:w,addEventListener:(name,fn)=>{(events[name]??=[]).push(fn);}});
  vm.runInContext(script,context);
  return {w,messages,context,emit:(name,event)=>events[name]?.forEach(fn=>fn(event))};
}
test('debug starts disabled and installs only once',()=>{
  const h=setup();h.emit('error',{message:'should not be recorded'});assert.equal(h.messages.length,1);assert.equal(h.messages[0].type,'ready');
  vm.runInContext(script,h.context);assert.equal(h.messages.length,1);
});
test('CSS load failures and JS errors are recorded only while enabled',()=>{
  const h=setup();h.w.__cinejoySetDebug(true);
  h.emit('error',{target:{tagName:'LINK',href:'https://cinejoy.pk/assets/app.css'}});
  h.emit('error',{target:h.w,message:'ReferenceError',filename:'https://cinejoy.pk/_app/app.js',lineno:8});
  assert.match(h.messages[1].message,/LINK failed to load/);assert.equal(h.messages[1].level,'ERROR');assert.match(h.messages[2].message,/:8/);
  h.w.__cinejoySetDebug(false);h.emit('offline');assert.equal(h.messages.length,3);
});
test('HTTP 503 is logged without consuming or replacing the response',async()=>{
  const response={ok:false,status:503,url:'https://cinejoy.pk/api/catalog',body:'untouched'};
  const h=setup(async()=>response);h.w.__cinejoySetDebug(true);
  const result=await h.w.fetch('/api/catalog');assert.equal(result,response);assert.match(h.messages[1].message,/HTTP 503/);assert.equal(h.messages[1].level,'ERROR');
});
test('fetch rejection remains the same error',async()=>{
  const error=new TypeError('Network failure');const h=setup(async()=>{throw error;});h.w.__cinejoySetDebug(true);
  await assert.rejects(h.w.fetch('/api/catalog'),e=>e===error);assert.equal(h.messages[1].source,'fetch');
});
test('resource load and rejected promises carry severity and bounded text',()=>{
  const h=setup();h.w.__cinejoySetDebug(true);h.emit('load',{target:{tagName:'SCRIPT',src:'https://cinejoy.pk/_app/app.js'}});
  h.emit('unhandledrejection',{reason:{message:'x'.repeat(6000)}});
  assert.equal(h.messages[1].level,'INFO');assert.equal(h.messages[2].level,'ERROR');assert.equal(h.messages[2].message.length,4000);
});
