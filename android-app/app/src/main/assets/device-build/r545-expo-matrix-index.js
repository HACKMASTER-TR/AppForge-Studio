import React from "react";
import {registerRootComponent} from "expo";
import {StatusBar, Text, TextInput, View, StyleSheet} from "react-native";
const styles = StyleSheet.create({
  root: {flex: 1, backgroundColor: "#07101F", justifyContent: "space-between"},
  edge: {backgroundColor: "#174A63", padding: 12, alignItems: "center"},
  center: {alignItems: "center", padding: 12},
  text: {color: "#FFFFFF", fontSize: 16},
  answer: {color: "#FFFFFF", fontSize: 22, fontWeight: "bold"},
  input: {backgroundColor: "#FFFFFF", color: "#111111", marginTop: 12, padding: 12, width: "80%"}
});
export default function App() {
  return <View style={styles.root}>
    <StatusBar hidden={false} barStyle="light-content" />
    <View style={styles.edge}><Text style={styles.text}>SAFE AREA TOP</Text></View>
    <View style={styles.center}>
      <Text style={styles.answer}>R88 {6 * 7}</Text>
      <TextInput style={styles.input} placeholder="Klavye testi" placeholderTextColor="#555555" />
    </View>
    <View style={styles.edge}><Text style={styles.text}>SAFE AREA BOTTOM</Text></View>
  </View>;
}
registerRootComponent(App);
