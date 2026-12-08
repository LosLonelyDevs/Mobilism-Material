import { useEffect, useState } from 'react';
import { api } from './api';
import { Button, Card, Heading, InputField, MultiTextInput, Notice, Skeleton, Text, VStack } from './ui';

const endpoint = '/api/control-config?view=gates';
const label = key => key.replace(/([a-z0-9])([A-Z])/g, (_, left, right) => left + ' ' + right.toLowerCase());

function GateEditor({ gate }) {
  const [saved, setSaved] = useState(gate);
  const [draft, setDraft] = useState(gate);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState('');
  const [message, setMessage] = useState('');
  const set = (field, value) => { setDraft(old => ({ ...old, [field]: value })); setMessage(''); };
  async function save(event) {
    event.preventDefault();
    setBusy(true); setError(''); setMessage('');
    try {
      const result = await api(endpoint, { method: 'PUT', body: { key: saved.key, revision: saved.revision,
        rollout: Number(draft.rollout), forceOn: draft.forceOn, forceOff: draft.forceOff } });
      setSaved(result); setDraft(result); setMessage('Gate saved.');
    } catch (e) { setError(e.message); }
    finally { setBusy(false); }
  }
  return <Card><form onSubmit={save}><fieldset className="control-workspace" disabled={busy}><VStack gap={16}>
    <Heading level={2}>{label(gate.name)}</Heading>
    <Text>App fallback is {gate.fallback ? 'on' : 'off'}.</Text>
    <InputField label="Rollout (%)" type="number" required min={0} max={100} step={1} value={draft.rollout}
      help="0 turns the gate off. 100 turns it on for everyone. Between those values, signed-in accounts are assigned consistently."
      onChange={e => set('rollout', e.target.value)} />
    <MultiTextInput label="Always on for usernames" values={draft.forceOn} onChange={names => set('forceOn', names)} maxTags={100} fullWidth />
    <MultiTextInput label="Always off for usernames" values={draft.forceOff} onChange={names => set('forceOff', names)} maxTags={100} fullWidth />
    {error && <div role="alert"><Notice variant="danger">{error}</Notice></div>}
    {message && <div role="status"><Notice>{message}</Notice></div>}
    <div><Button type="submit" variant="filled" loading={busy}
      disabled={busy || (saved.revision > 0 && JSON.stringify(draft) === JSON.stringify(saved))}>Save gate</Button></div>
  </VStack></fieldset></form></Card>;
}

export default function Gates() {
  const [gates, setGates] = useState(null);
  const [error, setError] = useState('');
  const [attempt, setAttempt] = useState(0);
  useEffect(() => {
    const abort = new AbortController();
    setError('');
    api(endpoint, { signal: abort.signal }).then(result => setGates(result.gates))
      .catch(e => { if (!abort.signal.aborted) setError(e.message); });
    return () => abort.abort();
  }, [attempt]);
  return <div className="page"><header className="page-heading"><Heading level={1}>Gates</Heading></header>
    <VStack gap={16}>{error ? <><Notice variant="danger">{error}</Notice><Button onClick={() => setAttempt(n => n + 1)}>Retry</Button></> :
      gates ? gates.map(gate => <GateEditor key={gate.key} gate={gate} />) : <Skeleton height={170} />}</VStack>
  </div>;
}
