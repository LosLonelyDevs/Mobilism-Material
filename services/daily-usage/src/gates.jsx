import { useEffect, useRef, useState } from 'react';
import { api } from './api';
import { Button, Card, Chip, Heading, HStack, Icon, InputField, SelectField, Notice, Skeleton, TextArea, VStack } from './ui';
import Audience, { AudienceTest, useReleaseCatalog } from './audience';
import { RuleCard, RuleEditor } from './rule-workspace';
import { collectUsernames, normalizeUsername, usernameHashInput } from '../public/audience.js';
import { audienceSummary } from '../public/notice-editor.js';
import { gateAudienceLimits, maxGateRules, resolveGate, sha256, validateGateRules } from '../public/gate-rules.js';
import { gateIdFromName } from '../public/gate-id.js';

const endpoint = '/api/control-config?view=gates';
const newRule = () => ({ audience: { type: 'everyone' }, rollout: 100 });
const newGate = () => ({ name: '', description: '', rules: [newRule()] });
const outcome = rollout => rollout === 0 ? 'False' : rollout === 100 ? 'True' : `True for ${rollout}%`;

function CopyGateId({ value }) {
  const [message, setMessage] = useState('');
  useEffect(() => {
    if (!message) return;
    const timeout = setTimeout(() => setMessage(''), 3000);
    return () => clearTimeout(timeout);
  }, [message]);

  async function copy() {
    try { await navigator.clipboard.writeText(value); setMessage('Copied'); }
    catch { setMessage('Select the ID and copy it manually.'); }
  }
  if (!value) return <span className="muted">Enter a name to generate the ID.</span>;
  return <span className="gate-id-copy">
    <button type="button" className="gate-id-text" onClick={copy} title="Copy gate ID" aria-label={`Copy gate ID ${value}`}>{value}</button>
    <span role="status" className="muted">{message}</span>
  </span>;
}

function wireRules(rules) {
  return rules.map(({ audience, rollout }) => {
    if (typeof rollout === 'string' && (!/^\d+$/.test(rollout) || +rollout < 1 || +rollout > 99))
      throw new Error('Enter a whole percentage from 1 to 99.');
    return { audience, rollout: Number(rollout) };
  });
}

function GateTest({ gate, draft, catalog, onClose }) {
  async function evaluate(context) {
    if (!draft && !gate.enabled) return { matches: false, title: 'False', text: 'This gate is disabled.' };
    const key = gate.key ?? gateIdFromName(gate.name);
    if (!key) throw new Error('Enter the gate name before testing.');
    const username = normalizeUsername(context.username);
    if (context.signedIn && !username) throw new Error('Enter a username or switch to signed out.');
    const digest = username && await sha256(usernameHashInput(username));
    const usernameHash = digest ? Array.from(new Uint8Array(digest), b => b.toString(16).padStart(2, '0')).join('') : null;
    const rules = validateGateRules(wireRules(gate.rules));
    const { index, value } = await resolveGate(key, rules, { ...context, username, usernameHash });
    return { matches: value, title: value ? 'True' : 'False', text: index < 0 ? 'Else · No audience matched.' :
      `Rule ${index + 1} matched · ${outcome(rules[index].rollout)}` };
  }
  return <AudienceTest title={draft ? 'Test rules as enabled' : 'Test gate'} evaluate={evaluate} onClose={onClose} catalog={catalog} />;
}

export default function Gates() {
  const [gates, setGates] = useState(null), [draft, setDraft] = useState(null), [test, setTest] = useState(null);
  const [error, setError] = useState(''), [busy, setBusy] = useState(false), [attempt, setAttempt] = useState(0);
  const { catalog, catalogError, loadCatalog } = useReleaseCatalog('/api/releases?view=gates');
  const heading = useRef(null), returnToList = useRef(false);
  const original = draft?.key && gates?.find(item => item.key === draft.key);
  const dirty = draft && (!original?.revision || JSON.stringify(original) !== JSON.stringify(draft));
  const rowIds = useRef([]);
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
  function edit(gate) { rowIds.current = gate.rules.map(() => crypto.randomUUID()); setDraft(structuredClone(gate)); setError(''); }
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
    try { save({ ...draft, rules: validateGateRules(wireRules(draft.rules)) }, draft.key ? 'PUT' : 'POST'); }
    catch (failure) { setError(failure.message); return; }
  }
  function changeRule(index, patch) {
    set('rules', draft.rules.map((rule, i) => i === index ? { ...rule, ...patch } : rule));
  }
  function moveRule(from, to) {
    const rules = [...draft.rules];
    rules.splice(to, 0, rules.splice(from, 1)[0]);
    rowIds.current.splice(to, 0, rowIds.current.splice(from, 1)[0]);
    set('rules', rules);
  }
  const names = collectUsernames((gates || []).flatMap(gate => gate.rules));
  const draftId = draft && (draft.key ?? gateIdFromName(draft.name));
  return <div className="page gates-page"><header className="page-heading" tabIndex={-1} ref={heading}><Heading level={1}>Gates</Heading>
    {!draft && <Button variant="filled" disabled={!gates || busy || gates.length >= 64} onClick={() => edit(newGate())}><Icon name="plus" size={17} /> Add gate</Button>}</header>
    {error && <div role="alert"><Notice variant="danger">{error}</Notice></div>}
    {draft ? <RuleEditor type="gate" editing={!!draft.key} dirty={dirty && draft.name.trim()} busy={busy}
      onClose={close} onSave={saveDraft} testLabel="Test rules as enabled" onTest={() => setTest(draft)}>
      <Card style={{ borderRadius: 20 }}><fieldset className="control-workspace" disabled={busy}>
        <div className="form-grid"><InputField label="Name" maxLength={120} value={draft.name} onChange={e => set('name', e.target.value)} />
          <div className="field"><span className="field-label">Permanent gate ID</span>
            <CopyGateId key={draftId} value={draftId} /></div>
          <div className="full-width"><TextArea label="Description" rows={2} maxLength={500} value={draft.description} onChange={e => set('description', e.target.value)} /></div>
        </div>
        {catalogError && <Notice variant="warning">{catalogError} <Button size="sm" onClick={loadCatalog}>Retry</Button></Notice>}
        <Heading level={2}>Audience rules</Heading>
        <p className="muted">The first matching audience decides the result.</p>
        {draft.rules.map((rule, i) => <section className="gate-branch" key={rowIds.current[i]} aria-label={`Rule ${i + 1}`}>
          <Heading level={3}>{i === 0 ? 'If' : 'Else if'} · Rule {i + 1}</Heading>
          <Audience audience={rule.audience} onChange={audience => changeRule(i, { audience })} usernames={names} catalog={catalog} {...gateAudienceLimits} />
          <div className="form-grid"><SelectField label="Return" value={rule.rollout === 0 ? 'false' : rule.rollout === 100 ? 'true' : 'percent'}
            options={[[ 'true', 'True' ], [ 'false', 'False' ], [ 'percent', 'True for a percentage' ]]}
            onChange={value => changeRule(i, { rollout: value === 'true' ? 100 : value === 'false' ? 0 : 50 })} />
            {rule.rollout !== 0 && rule.rollout !== 100 && <InputField label="Matching accounts (%)" type="number" min={1} max={99} step={1}
              value={rule.rollout} help="The username hash keeps each account in the same rollout group. Guests receive false."
              onChange={e => changeRule(i, { rollout: e.target.value })} />}</div>
          <HStack gap={8} style={{ flexWrap: 'wrap' }}>
            <Button size="sm" disabled={i === 0} onClick={() => moveRule(i, i - 1)}>Move up</Button>
            <Button size="sm" disabled={i === draft.rules.length - 1} onClick={() => moveRule(i, i + 1)}>Move down</Button>
            <Button size="sm" onClick={() => { rowIds.current.splice(i, 1); set('rules', draft.rules.filter((_, n) => n !== i)); }}>Remove rule</Button>
          </HStack>
        </section>)}
        <div><Button disabled={draft.rules.length >= maxGateRules} onClick={() => {
          rowIds.current.push(crypto.randomUUID()); set('rules', [...draft.rules, newRule()]);
        }}>Add audience rule</Button></div>
        <p className="gate-else"><strong>Else</strong> · Always false</p>
      </fieldset></Card>
    </RuleEditor> : <VStack gap={16} style={{ alignItems: 'stretch' }}>{!gates ? error ?
      <Button onClick={() => { setError(''); setAttempt(n => n + 1); }}>Retry</Button> : <Skeleton height={170} /> :
      gates.map(gate => <RuleCard key={gate.key} title={gate.name} type="Feature gate" message={gate.description}
        catalog={catalog} enabled={gate.enabled} canEnable={gate.revision > 0} busy={busy}
        onEdit={() => edit(gate)} onEnable={enabled => save({ key: gate.key, revision: gate.revision, enabled })}
        testLabel={`Test ${gate.name}`} onTest={() => setTest(gate)}>
        <ol className="gate-rule-summary">{gate.rules.map((rule, i) => <li key={i}>{audienceSummary(rule.audience, catalog.versions)} → {outcome(rule.rollout)}</li>)}</ol>
        <span>Else · Always false</span>
        <HStack gap={8} style={{ flexWrap: 'wrap' }}><CopyGateId value={gate.key} />
          <Chip size="small" label={gate.fallback == null ? 'Awaiting app registration' : `App fallback: ${gate.fallback ? 'on' : 'off'}`} /></HStack>
      </RuleCard>)}</VStack>}
    {test && <GateTest gate={test} draft={!!draft} onClose={() => setTest(null)} catalog={catalog} />}
  </div>;
}
