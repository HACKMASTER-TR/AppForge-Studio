import React, {useEffect,useState} from "react";
import {registerRootComponent} from "expo";
import {NativeModules,StatusBar,Text,TextInput,View} from "react-native";
import python from "./r586-data.json";
function App(){
 const [result,setResult]=useState("R586_PENDING");
 useEffect(()=>{
  let mounted=true;
  (async()=>{
   try {
    const bridge=NativeModules.AppForgeR586;
    if(!bridge || typeof bridge.answer!=="function")throw Error("BRIDGE_MISSING");
    const answer=await bridge.answer();
    if(answer!==42 || answer!==python.value)throw Error("MISMATCH");
    if(mounted)setResult("R586_EXPO_RUST_PYTHON_RESULT_42");
   }catch(e){if(mounted)setResult("R586_FAIL: "+String(e));}
  })();
  return ()=>{mounted=false;};
 },[]);
 return <View style={{flex:1,backgroundColor:"#07101F",justifyContent:"center",padding:20}}>
  <StatusBar hidden={false} barStyle="light-content"/>
  <Text style={{color:"white",fontSize:20}}>{result}</Text>
  <Text style={{color:"white"}}>Python data: {python.value}</Text>
  <TextInput style={{backgroundColor:"white",marginTop:12,padding:12}} placeholder="Klavye testi"/>
 </View>;
}
registerRootComponent(App);
