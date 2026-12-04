const {test}=require('node:test');
const assert=require('node:assert/strict');
const fs=require('node:fs');
const {JSDOM}=require('jsdom');
const script=fs.readFileSync(__dirname+'/../app/src/main/assets/android-ready.js','utf8');
function fixture(html,url='https://cinejoy.pk/settings'){
 const dom=new JSDOM(html,{url,runScripts:'outside-only'}),w=dom.window;
 Object.defineProperty(w.document,'readyState',{value:'interactive',configurable:true});
 w.HTMLElement.prototype.getClientRects=function(){return this.hidden?[]:[{width:200,height:150}]};
 w.HTMLElement.prototype.getBoundingClientRect=function(){return {width:200,height:150,top:0,bottom:150,left:0,right:200}};
 return {w,doc:w.document,probe:()=>w.eval(script),close:()=>w.close()};
}
for(const [title,html,result] of [
 ['empty bootstrap','<script>/* loading */</script>',false],
 ['navigation/footer are not content','<header><h1>CineJoy</h1><button>Settings</button></header><nav><a href="/movie/1">A</a><a href="/movie/2">B</a><a href="/movie/3">C</a><a href="/movie/4">D</a></nav><footer>App created by EMFLO. Long legal notice.</footer>',false],
 ['skeleton alone','<main><h2>Movies</h2><div class="skeleton"><button>Play</button></div></main>',false],
 ['catalogue ready','<main><h2>Movies</h2><a href="/movie/1">A movie</a></main>',true],
 ['settings ready','<main><h1>Appearance</h1><button>Theme</button></main>',true],
 ['sign in ready','<main><h1>Sign in</h1><input type="email"></main>',true],
 ['site error visible','<main><div role="alert">We could not load the catalogue. Retry.</div></main>',true],
 ['player ready','<main><video></video></main>',true],
 ['busy main stays covered','<main aria-busy="true"><h1>Movies</h1><button>Play</button></main>',false]
]) test(title,()=>{const f=fixture(html);try{assert.equal(f.probe(),result)}finally{f.close()}});
test('critical app CSS must finish but third-party fonts do not block',()=>{const f=fixture('<head><link rel="stylesheet" href="/_app/immutable/assets/main.css"><link rel="stylesheet" href="https://fonts.googleapis.com/test"></head><main><h1>Library</h1><button>Sort</button></main>');try{assert.equal(f.probe(),false);Object.defineProperty(f.doc.querySelector('link'),'sheet',{value:{}});assert.equal(f.probe(),true)}finally{f.close()}});
test('visible artwork waits while lazy offscreen artwork and failed images do not',()=>{const f=fixture('<main><h1>Movies</h1><button>Play</button><img src="/hero.jpg"></main>');try{const image=f.doc.querySelector('img');Object.defineProperty(image,'complete',{value:false,configurable:true});assert.equal(f.probe(),false);image.getBoundingClientRect=()=>({width:200,height:150,top:900,bottom:1050,left:0,right:200});assert.equal(f.probe(),true);image.getBoundingClientRect=()=>({width:200,height:150,top:0,bottom:150,left:0,right:200});Object.defineProperty(image,'complete',{value:true});assert.equal(f.probe(),true)}finally{f.close()}});

test('home provider controls alone never dismiss the initial splash',()=>{const f=fixture('<div><h2>Browse by Provider</h2><a href="/provider/8">Netflix</a><h2>Movies on</h2><button>Netflix</button></div>','https://cinejoy.pk/');try{assert.equal(f.probe(),false)}finally{f.close()}});
test('loaded cards below an unfinished hero keep the cover, then release once hero settles',()=>{const f=fixture('<div class="skeleton">Loading hero</div><h2>Movies</h2><a href="/movie/123">Title</a>','https://cinejoy.pk/');try{assert.equal(f.probe(),false);f.doc.querySelector('.skeleton').remove();assert.equal(f.probe(),true)}finally{f.close()}});
test('offscreen skeleton rows do not delay a usable first screen',()=>{const f=fixture('<a href="/movie/123">Title</a><div class="skeleton"></div>','https://cinejoy.pk/');try{f.doc.querySelector('.skeleton').getBoundingClientRect=()=>({width:200,height:200,top:1500,bottom:1700});assert.equal(f.probe(),true)}finally{f.close()}});
