import React, {useEffect, useState} from 'react';
import {
  View,
  Text,
  ScrollView,
  StatusBar,
  StyleSheet,
  NativeModules
} from 'react-native';

export default function App() {
  const [result, setResult] = useState(null);
  const [error, setError] = useState('');
  const [bridge, setBridge] = useState(false);

  useEffect(() => {
    try {
      const module = NativeModules.AppForgeRustJsi;

      if (!module || !module.install()) {
        throw new Error('JSI bridge unavailable');
      }

      setBridge(true);

      if (typeof global.appforgeRustAnswer !== 'function') {
        throw new Error('Rust function unavailable');
      }

      const answer = global.appforgeRustAnswer();
      setResult(answer);

      if (answer !== 42) {
        throw new Error('Unexpected Rust result');
      }
    } catch (e) {
      setError(String(e.message || e));
    }
  }, []);

  const success = bridge && result === 42 && !error;

  return (
    <View style={styles.screen}>
      <StatusBar
        hidden={false}
        barStyle="light-content"
      />

      <ScrollView
        contentContainerStyle={styles.content}
      >
        <Text style={styles.title}>
          RUST EXPO JSI TEST
        </Text>

        <Text style={styles.pass}>
          React Native: PASS
        </Text>

        <Text style={bridge ? styles.pass : styles.pending}>
          Native library: {bridge ? 'PASS' : 'PENDING'}
        </Text>

        <Text style={bridge ? styles.pass : styles.pending}>
          JSI bridge: {bridge ? 'PASS' : 'PENDING'}
        </Text>

        <Text style={result === 42 ? styles.result : styles.pending}>
          Result: {result ?? '---'}
        </Text>

        <Text style={success ? styles.result :
          error ? styles.fail : styles.pending}>
          {success ? 'SUCCESS' :
            error ? 'FAILED' : 'TESTING'}
        </Text>

        {!!error && (
          <Text style={styles.fail}>{error}</Text>
        )}
      </ScrollView>
    </View>
  );
}

const styles = StyleSheet.create({
  screen: {
    flex: 1,
    backgroundColor: '#000000'
  },
  content: {
    flexGrow: 1,
    justifyContent: 'center',
    alignItems: 'center',
    paddingHorizontal: 24,
    paddingTop: (StatusBar.currentHeight || 24) + 24,
    paddingBottom: 48
  },
  title: {
    color: '#FFFFFF',
    fontSize: 24,
    fontWeight: 'bold',
    textAlign: 'center',
    marginBottom: 32
  },
  pass: {
    color: '#22C55E',
    fontSize: 19,
    textAlign: 'center',
    marginVertical: 7
  },
  result: {
    color: '#22C55E',
    fontSize: 30,
    fontWeight: 'bold',
    textAlign: 'center',
    marginTop: 20
  },
  pending: {
    color: '#FACC15',
    fontSize: 19,
    textAlign: 'center',
    marginVertical: 7
  },
  fail: {
    color: '#EF4444',
    fontSize: 18,
    textAlign: 'center',
    marginTop: 12
  }
});
