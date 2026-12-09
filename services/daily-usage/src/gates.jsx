import { useEffect, useRef, useState } from 'react';
import { api } from './api';
import { Button, Card, Chip, Heading, HStack, Icon, InputField, MultiTextInput, Notice, Skeleton, TextArea, VStack } from './ui';
import Audience, { AudienceTest, useReleaseCatalog } from './audience';
import { RuleCard, RuleEditor } from './rule-workspace';
import { collectUsernames, validateAudience } from '../public/audience.js';

const endpoint = '/api/control-config?view=gates';
const newGate = () => ({ name: '', description: '', audience: { type: 'everyone' }, rollout: 100, forceOn: [], forceOff: [] });

export default function Gates() {
  const [gates, setGates] = useState(null), [draft, setDraft] = useState(null), [test, setTest] = useState(null);
  const [error, setError] = useState(''), [busy, setBusy] = useState(false), [attempt, setAttempt] = useState(0);
  const { catalog, catalogError, loadCatalog } = useReleaseCatalog('/api/releases?view=gates');
  const heading = useRef(null), returnToList = useRef(false);
  const original = draft?.key && gates?.find(item => item.key === draft.key);
  const dirty = draft && (!original?.revision || JSON.stringify(original) !== JSON.stringify(draft));
  useEffect(() => {
    const abort = new AbortController();
    api(endpoint, { signal: abort.signal }).then(result => { if (!abort.signal.aborted) setGates(result.gates); })
      .catch(failure => { if (!abort.signal.aborted) setError(failure.message); });
    return () => abort.abort();
  }, [attempt]);
  useEffect(() => {
    if (!dirty) return;
    const warn = event => { event.preventDefault(); event.returnValue = ''; };
    window.addEventListener('beforeunload', warn);
    return () => window.removeEventListener('beforeunload', warn);
  }, [dirty]);
  useEffect(() => {
    if (!draft && returnToList.current) {
      heading.current?.focus();
      returnToList.current = false;
    }
  }, [draft]);
  function close() { returnToList.current = true; setDraft(null); setError(''); }
  function edit(gate) { setDraft(structuredClone(gate)); setError(''); }
  function set(field, value) { setDraft(old => ({ ...old, [field]: value })); }
  async function save(body, method = 'PUT') {
    setBusy(true); setError('');
    try {
      const saved = await api(endpoint, { method, body });
      setGates(old => old.some(gate => gate.key === saved.key)
        ? old.map(gate => gate.key === saved.key ? saved : gate) : [...old, saved]);
      if (draft) close();
    } catch (failure) { setError(failure.message); }
    finally { setBusy(false); }
  }
  function saveDraft() {
    try { validateAudience(draft.audience); }
    catch (failure) { setError(failure.message); return; }
    save({ ...draft, rollout: Number(draft.rollout) }, draft.key ? 'PUT' : 'POST');
  }
  const names = collectUsernames(gates || []);
  return <div className="page"><header className="page-heading" tabIndex={-1} ref={heading}><Heading level={1}>Gates</Heading>
    {!draft && <Button variant="filled" disabled={!gates || busy || gates.length >= 64} onClick={() => edit(newGate())}><Icon name="plus" size={17} /> Add gate</Button>}</header>
    {error && <div role="alert"><Notice variant="danger">{error}</Notice></div>}
    {draft ? <RuleEditor type="gate" editing={!!draft.key} dirty={dirty && draft.name.trim() && draft.rollout !== ''} busy={busy}
      onClose={close} onSave={saveDraft} testLabel="Test audience" onTest={() => setTest(draft.audience)}>
      <Card style={{ borderRadius: 20 }}><fieldset className="control-workspace" disabled={busy}>
        <div className="form-grid"><InputField label="Name" maxLength={120} value={draft.name} onChange={e => set('name', e.target.value)} />
          <InputField label="Rollout (%)" type="number" required min={0} max={100} step={1} value={draft.rollout}
            help="Percentage of matching accounts enabled. Signed-out devices participate at 100%."
            onChange={e => set('rollout', e.target.value === '' ? '' : Number(e.target.value))} />
          <div className="full-width"><TextArea label="Description" rows={2} maxLength={500} value={draft.description} onChange={e => set('description', e.target.value)} /></div>
        </div>
        {catalogError && <Notice variant="warning">{catalogError} <Button size="sm" onClick={loadCatalog}>Retry</Button></Notice>}
        <Audience audience={draft.audience} onChange={value => set('audience', value)} usernames={names} catalog={catalog} />
        <div className="form-grid"><MultiTextInput label="Always on within audience" values={draft.forceOn} onChange={value => set('forceOn', value)} maxTags={100} fullWidth />
          <MultiTextInput label="Always off within audience" values={draft.forceOff} onChange={value => set('forceOff', value)} maxTags={100} fullWidth /></div>
      </fieldset></Card>
    </RuleEditor> : <VStack gap={16} style={{ alignItems: 'stretch' }}>{!gates ? error ?
      <Button onClick={() => { setError(''); setAttempt(n => n + 1); }}>Retry</Button> : <Skeleton height={170} /> :
      gates.map(gate => <RuleCard key={gate.key} title={gate.name} type="Feature gate" message={gate.description}
        audience={gate.audience} catalog={catalog} enabled={gate.enabled} canEnable={gate.revision > 0} busy={busy}
        onEdit={() => edit(gate)} onEnable={enabled => save({ key: gate.key, revision: gate.revision, enabled })}
        testLabel={`Test audience for ${gate.name}`} onTest={() => setTest(gate.audience)}>
        <span>{gate.rollout}% rollout</span>
        <HStack gap={8} style={{ flexWrap: 'wrap' }}><Chip size="small" label={`ID: ${gate.key}`} />
          <Chip size="small" label={gate.fallback == null ? 'Awaiting app registration' : `App fallback: ${gate.fallback ? 'on' : 'off'}`} /></HStack>
      </RuleCard>)}</VStack>}
    {test && <AudienceTest title="Test gate audience" audience={test} onClose={() => setTest(null)} catalog={catalog} />}
  </div>;
}
