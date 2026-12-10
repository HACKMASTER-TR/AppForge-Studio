"use strict";
const assert=require("node:assert/strict"),test=require("node:test");
const dual=require("./r545-dual-mode.cjs");
test("nested sync async and callback modes preserve receiver",async()=>{
    const op=dual({sync(x){return this.base+x;},async(x){return Promise.resolve(this.base+x+1);}});
    const wrapped=dual(function*(x){return 2*(yield* op.call(this,x));});
    const receiver={base:3};
    assert.equal(wrapped.sync.call(receiver,4),14);
    assert.equal(await wrapped.async.call(receiver,4),16);
    assert.equal(await new Promise((r,j)=>wrapped.errback.call(receiver,4,(e,v)=>e?j(e):r(v))),16);
});
test("synchronous errback and delayed callback, duplicate completion",async()=>{
    let count=0;
    const op=dual({sync:()=>1,errback(cb){cb(null,2);cb(null,3);}});
    op.errback((e,v)=>{assert.ifError(e);assert.equal(v,2);count++;});
    assert.equal(count,1);
    const later=dual({sync:()=>1,errback(cb){setImmediate(()=>cb(null,7));}});
    assert.equal(await later.async(),7);
});
test("throw and rejection propagate into generator and callback",async()=>{
    const failure=new Error("fixture");
    const op=dual({sync(){throw failure;},async(){return Promise.reject(failure);}});
    const safe=dual(function*(){try{yield* op();}catch(e){return e.message;}});
    assert.equal(safe.sync(),"fixture");assert.equal(await safe.async(),"fixture");
    await assert.rejects(op.async(),e=>e===failure);
    assert.throws(()=>op.sync(),e=>e===failure);
});
test("all preserves ordering; race uses first completion",async()=>{
    const slow=dual({sync:()=>1,errback(cb){setTimeout(()=>cb(null,1),20);}});
    const fast=dual({sync:()=>2,errback(cb){cb(null,2);}});
    assert.deepEqual(dual.all.sync([slow(),fast()]),[1,2]);
    assert.deepEqual(await dual.all.async([slow(),fast()]),[1,2]);
    assert.equal(dual.race.sync([slow(),fast()]),1);
    assert.equal(await dual.race.async([slow(),fast()]),2);
    assert.deepEqual(await dual.all.async([]),[]);
    assert.throws(()=>dual.race.sync([]),{code:"GENSYNC_RACE_NONEMPTY"});
});
test("reject invalid yields and options; iterative sync callback progress",async()=>{
    assert.throws(()=>dual({sync:()=>0,async:()=>0,errback(){}}),{code:"GENSYNC_OPTIONS_ERROR"});
    const invalid=dual(function*(){yield 1;});
    assert.throws(()=>invalid.sync(),{code:"GENSYNC_EXPECTED_START"});
    const one=dual({sync:()=>1});
    const many=dual(function*(){let sum=0;for(let i=0;i<10000;i++)sum+=yield* one();return sum;});
    assert.equal(await many.async(),10000);
});
