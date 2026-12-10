"use strict";
// AppForge independent dual-mode execution experiment. Not a gensync release.
// All operation tokens are private to this module; no external dependency.
const TOKEN=Symbol("AppForge.dualMode");
function fault(code,message){return Object.assign(new Error(message),{code});}
function validate(step){
    if(!step||step[TOKEN]!==true)throw fault("GENSYNC_EXPECTED_START","Unsupported generator yield");
    return step;
}
function runSync(iterator){
    let method="next",value;
    for(;;){
        const result=iterator[method](value);
        if(result.done)return result.value;
        try{value=validate(result.value).sync();method="next";}
        catch(error){value=error;method="throw";}
    }
}
function runAsync(iterator,complete){
    let ended=false;
    function finish(ok,value){if(!ended){ended=true;complete(ok,value);}}
    function advance(method,value){
        while(!ended){
            let result,operation;
            try{result=iterator[method](value);if(!result.done)operation=validate(result.value);}
            catch(error){finish(false,error);return;}
            if(result.done){finish(true,result.value);return;}
            let immediate=true,settled=false,outcome;
            function settle(ok,v){
                if(settled||ended)return;
                settled=true;
                if(immediate)outcome=[ok,v];
                else advance(ok?"next":"throw",v);
            }
            try{operation.start(settle);}catch(error){settle(false,error);}
            immediate=false;
            if(!settled)return;
            [method,value]=[outcome[0]?"next":"throw",outcome[1]];
        }
    }
    advance("next",undefined);
}
function operation(sync,start){return {[TOKEN]:true,sync,start};}
function dual(spec){
    let generator,name,arity;
    if(typeof spec==="function"){generator=spec;name=spec.name;arity=spec.length;}
    else{
        if(!spec||typeof spec.sync!=="function"||
            (spec.async!==undefined&&typeof spec.async!=="function")||
            (spec.errback!==undefined&&typeof spec.errback!=="function")||
            (spec.async&&spec.errback))throw fault("GENSYNC_OPTIONS_ERROR","Invalid dual-mode options");
        name=spec.name??spec.sync.name;arity=spec.arity??spec.sync.length;
        generator=function*(...args){
            const receiver=this;
            return yield operation(
                ()=>spec.sync.apply(receiver,args),
                done=>{
                    if(spec.errback)spec.errback.apply(receiver,[...args,(error,value)=>done(error==null,error==null?value:error)]);
                    else if(spec.async)Promise.resolve(spec.async.apply(receiver,args)).then(v=>done(true,v),e=>done(false,e));
                    else done(true,spec.sync.apply(receiver,args));
                });
        };
    }
    function wrapped(...args){return generator.apply(this,args);}
    Object.defineProperties(wrapped,{name:{value:name,configurable:true},length:{value:arity,configurable:true}});
    wrapped.sync=function(...args){return runSync(generator.apply(this,args));};
    wrapped.async=function(...args){const receiver=this;return new Promise((resolve,reject)=>runAsync(generator.apply(receiver,args),(ok,v)=>ok?resolve(v):reject(v)));};
    wrapped.errback=function(...args){
        const cb=args.pop();
        if(typeof cb!=="function")throw fault("GENSYNC_ERRBACK_NO_CALLBACK","Callback required");
        let iterator;
        try{iterator=generator.apply(this,args);}catch(error){cb(error);return;}
        runAsync(iterator,(ok,v)=>ok?cb(undefined,v):cb(v));
    };
    return wrapped;
}
function aggregate(race){
    return dual({name:race?"race":"all",arity:1,
        sync(iterable){
            const items=Array.from(iterable);
            if(race&&!items.length)throw fault("GENSYNC_RACE_NONEMPTY","Race requires an item");
            return race?runSync(items[0]):items.map(runSync);
        },
        errback(iterable,cb){
            const items=Array.from(iterable),values=new Array(items.length);
            if(!items.length){
                if(race)cb(fault("GENSYNC_RACE_NONEMPTY","Race requires an item"));
                else queueMicrotask(()=>cb(undefined,[]));
                return;
            }
            let pending=items.length,ended=false;
            function finish(err,value){if(!ended){ended=true;cb(err,value);}}
            items.forEach((item,index)=>runAsync(item,(ok,value)=>{
                if(!ok){finish(value);return;}
                if(race){finish(undefined,value);return;}
                values[index]=value;
                if(--pending===0)finish(undefined,values);
            }));
        }});
}
dual.all=aggregate(false);dual.race=aggregate(true);
module.exports=dual;
