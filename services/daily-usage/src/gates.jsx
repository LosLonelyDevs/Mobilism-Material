import { useEffect, useRef, useState } from 'react';
import { closestCenter, DndContext, KeyboardSensor, PointerSensor, useSensor, useSensors } from '@dnd-kit/core';
import { arrayMove, SortableContext, sortableKeyboardCoordinates, useSortable, verticalListSortingStrategy } from '@dnd-kit/sortable';
import { CSS } from '@dnd-kit/utilities';
import { api } from './api';
import { Action, Button, Card, Heading, Icon, IconButton, InputField, Modal, Notice, Skeleton, TextArea } from './ui';
import Audience, { AudienceTest, useReleaseCatalog } from './audience';
import { RuleCard, RuleEditor } from './rule-workspace';
import { collectUsernames, normalizeUsername, usernameHashInput } from '../public/audience.js';
import { audienceSummary } from '../public/notice-editor.js';
import { gateAudienceLimits, maxGateRules, resolveGate, sha256, validateGateRules } from '../public/gate-rules.js';
import { gateIdFromName } from '../public/gate-id.js';
import { percentage } from '../public/metrics.js';

const endpoint = '/api/control-config?view=gates';
const newRule = () => ({ audience: { type: 'everyone' }, rollout: 100 });
const newGate = () => ({ name: '', description: '', sampleRate: 0, rules: [newRule()] });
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

function GateBranch({ id, index, rule, canDrag, onChange, onRemove, usernames, catalog }) {
  const { attributes, listeners, setNodeRef, setActivatorNodeRef, transform, transition, isDragging } =
    useSortable({ id, disabled: !canDrag });
  return <section ref={setNodeRef} className="gate-branch" aria-label={`Rule ${index + 1}`} data-dragging={isDragging || undefined}
    style={{ transform: CSS.Translate.toString(transform), transition }}>
    <header className="gate-branch-header">
      <IconButton {...attributes} {...listeners} ref={setActivatorNodeRef} disabled={!canDrag} size="sm"
        className="ahfu-touch-target gate-drag-handle" style={{ cursor: isDragging ? 'grabbing' : 'grab' }}
        aria-label={`Drag rule ${index + 1}`}><Icon name="grip" /></IconButton>
      <Heading level={3}>{index === 0 ? 'If' : 'Else if'}</Heading>
      <InputField label="% pass" type="number" min={0} max={100} step={1} inputMode="numeric" required
        value={rule.rollout} onChange={e => onChange({ rollout: e.target.value === '' ? '' : e.target.valueAsNumber })} />
      <Action icon="trash" label={`Remove rule ${index + 1}`} size="sm" onClick={onRemove} />
    </header>
    <Audience audience={rule.audience} onChange={audience => onChange({ audience })} usernames={usernames} catalog={catalog} {...gateAudienceLimits} />
  </section>;
}

function GateRuleSummary({ rules, catalog }) {
  const row = (label, audience, rollout) => <><th scope="row"><span className="gate-when">{label}</span> {audience}</th>
    <td><span className="pass-meter" aria-hidden="true"><i style={{ width: rollout + '%' }} /></span>{rollout}%</td></>;
  return <table className="gate-rule-summary" aria-label="Gate evaluation order">
    <thead><tr><th scope="col">Audience</th><th scope="col">% pass</th></tr></thead>
    <tbody>{rules.map((rule, i) => <tr key={i}>{row(i === 0 ? 'If' : 'Else if', audienceSummary(rule.audience, catalog.versions), rule.rollout)}</tr>)}
      <tr className="gate-default-row">{row('Else', 'All other requests', 0)}</tr></tbody>
  </table>;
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
    const rules = validateGateRules(gate.rules);
    const { index, value } = await resolveGate(key, rules, { ...context, username, usernameHash });
    return { matches: value, title: value ? 'True' : 'False', text: index < 0 ? 'Else · No audience matched.' :
      `Rule ${index + 1} matched · ${outcome(rules[index].rollout)}` };
  }
  return <AudienceTest title={draft ? 'Test rules as enabled' : 'Test gate'} evaluate={evaluate} onClose={onClose} catalog={catalog} />;
}

export default function Gates() {
  const [gates, setGates] = useState(null), [draft, setDraft] = useState(null), [test, setTest] = useState(null);
  const [metrics, setMetrics] = useState([]);
  const [syncVersion, setSyncVersion] = useState(null), [confirmSync, setConfirmSync] = useState(false);
  const [requested, setRequested] = useState(false);
  const [error, setError] = useState(''), [busy, setBusy] = useState(false), [attempt, setAttempt] = useState(0);
  const { catalog, catalogError, loadCatalog } = useReleaseCatalog('/api/releases?view=gates');
  const heading = useRef(null), returnToList = useRef(false);
  const original = draft?.key && gates?.find(item => item.key === draft.key);
  const dirty = draft && (!original?.revision || JSON.stringify(original) !== JSON.stringify(draft));
  const rowIds = useRef([]);
  const sensors = useSensors(useSensor(PointerSensor, { activationConstraint: { distance: 5 } }),
    useSensor(KeyboardSensor, { coordinateGetter: sortableKeyboardCoordinates }));
  const position = id => rowIds.current.indexOf(id) + 1;
  const announcements = {
    onDragStart: ({ active }) => `Picked up rule ${position(active.id)}.`,
    onDragOver: ({ over }) => over ? `Position ${position(over.id)} of ${rowIds.current.length}.` : undefined,
    onDragEnd: ({ over }) => over ? 'Rule dropped.' : 'Order unchanged.',
    onDragCancel: () => 'Reordering canceled.',
  };
  useEffect(() => {
    const abort = new AbortController();
    api(endpoint, { signal: abort.signal }).then(result => {
      if (!abort.signal.aborted) { setGates(result.gates); setMetrics(result.metrics || []); setSyncVersion(result.syncVersion); }
    })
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
  async function requestSync() {
    setBusy(true); setError(''); setRequested(false);
    try {
      const result = await api(endpoint + '&action=sync', { method: 'POST', body: { syncVersion } });
      setSyncVersion(result.syncVersion);
      setRequested(true);
    } catch (failure) { setError(failure.message); }
    finally { setBusy(false); setConfirmSync(false); }
  }
  function saveDraft() {
    try { save({ ...draft, rules: validateGateRules(draft.rules) }, draft.key ? 'PUT' : 'POST'); }
    catch (failure) { setError(failure.message); return; }
  }
  function changeRule(index, patch) {
    set('rules', draft.rules.map((rule, i) => i === index ? { ...rule, ...patch } : rule));
  }
  function dropRule({ active, over }) {
    if (!over || active.id === over.id) return;
    const from = rowIds.current.indexOf(active.id), to = rowIds.current.indexOf(over.id);
    rowIds.current = arrayMove(rowIds.current, from, to);
    set('rules', arrayMove(draft.rules, from, to));
  }
  const names = collectUsernames((gates || []).flatMap(gate => gate.rules));
  const draftId = draft && (draft.key ?? gateIdFromName(draft.name));
  return <div className="page gates-page"><header className="page-heading" tabIndex={-1} ref={heading}><Heading level={1}>Gates</Heading>
    {!draft && <div className="gate-actions">
      <span role="status">{requested && 'Sync requested · '}{syncVersion != null && `Version ${syncVersion}`}</span>
      <Button disabled={syncVersion == null || busy} onClick={() => setConfirmSync(true)}>Request gate sync</Button>
      <Button variant="filled" disabled={!gates || busy || gates.length >= 64} onClick={() => edit(newGate())}><Icon name="plus" size={17} /> Add gate</Button>
    </div>}</header>
    <Modal open={confirmSync} onClose={() => !busy && setConfirmSync(false)} title="Request a gate sync on all devices?" size="small"
      footer={<><Button disabled={busy} onClick={() => setConfirmSync(false)}>Cancel</Button>
        <Button variant="filled" disabled={busy} onClick={requestSync}>Request sync</Button></>}>
      This raises the sync version to {syncVersion + 1}. Supported devices will refresh all saved gates on their next API response.
      Offline devices will catch up when they reconnect. The regular 24-hour check stays on schedule.
    </Modal>
    {error && <div role="alert"><Notice variant="danger">{error}</Notice></div>}
    {draft ? <RuleEditor type="gate" editing={!!draft.key} dirty={dirty && draft.name.trim()} busy={busy}
      onClose={close} onSave={saveDraft} testLabel="Test rules as enabled" onTest={() => setTest(draft)}>
      <Card style={{ borderRadius: 20 }}><fieldset className="control-workspace" disabled={busy}>
        <div className="form-grid"><InputField label="Name" maxLength={120} value={draft.name} onChange={e => set('name', e.target.value)} />
          <div className="field"><span className="field-label">Permanent gate ID</span>
            <CopyGateId key={draftId} value={draftId} /></div>
          <div className="full-width"><TextArea label="Description" rows={2} maxLength={500} value={draft.description} onChange={e => set('description', e.target.value)} /></div>
          <InputField label="Metrics sampling (%)" type="number" required min={0} max={100} step={1} inputMode="numeric"
            value={draft.sampleRate} onChange={e => set('sampleRate', e.target.value === '' ? '' : e.target.valueAsNumber)}
            help="0 turns reporting off. 100 counts every check on participating installations." />
        </div>
        {catalogError && <Notice variant="warning">{catalogError} <Button size="sm" onClick={loadCatalog}>Retry</Button></Notice>}
        <Heading level={2}>Audience rules</Heading>
        <p className="muted">The first matching audience decides the result.</p>
        <DndContext sensors={sensors} collisionDetection={closestCenter} onDragEnd={dropRule} accessibility={{ announcements }}>
          <SortableContext items={rowIds.current} strategy={verticalListSortingStrategy}>
            {draft.rules.map((rule, i) => <GateBranch key={rowIds.current[i]} id={rowIds.current[i]} index={i} rule={rule}
              canDrag={draft.rules.length > 1} usernames={names} catalog={catalog} onChange={patch => changeRule(i, patch)}
              onRemove={() => { rowIds.current = rowIds.current.filter((_, n) => n !== i); set('rules', draft.rules.filter((_, n) => n !== i)); }} />)}
          </SortableContext>
        </DndContext>
        <div><Button disabled={draft.rules.length >= maxGateRules} onClick={() => {
          rowIds.current = [...rowIds.current, crypto.randomUUID()]; set('rules', [...draft.rules, newRule()]);
        }}>Add audience rule</Button></div>
        <p className="gate-else"><strong>Else</strong> · Always false</p>
      </fieldset></Card>
    </RuleEditor> : <div className="gate-cards">{!gates ? error ?
      <Button onClick={() => { setError(''); setAttempt(n => n + 1); }}>Retry</Button> : <Skeleton height={170} /> :
      gates.map(gate => <RuleCard key={gate.key} title={gate.name} message={gate.description}
        metadata={<div className="gate-meta"><CopyGateId value={gate.key} /><span>
          {gate.firstSeenVersion ? `First seen in v${gate.firstSeenVersion}` :
            gate.fallback == null ? 'Awaiting app registration' : 'Awaiting first sync'}
        </span></div>}
        catalog={catalog} enabled={gate.enabled} canEnable={gate.revision > 0} busy={busy}
        onEdit={() => edit(gate)} onEnable={enabled => save({ key: gate.key, revision: gate.revision, enabled })}
        testLabel={`Test ${gate.name}`} testButtonText="Test gate" onTest={() => setTest(gate)}>
        <GateRuleSummary rules={gate.rules} catalog={catalog} />
        <details className="gate-checks"><summary>Daily checks · {gate.sampleRate}% sampling</summary>
          {metrics.some(row => row.key === gate.key) ? <table aria-label={`Sampled checks for ${gate.name}`}>
            <thead><tr><th>Day (UTC)</th><th>Sampled checks</th><th>Pass rate</th></tr></thead>
            <tbody>{metrics.filter(row => row.key === gate.key).map(row => <tr key={row.day}><th scope="row">{row.day}</th>
              <td>{BigInt(row.checks).toLocaleString()}</td><td>{percentage(row.passed, row.checks)}%</td></tr>)}</tbody>
          </table> : <p>No sampled checks reported for the last seven completed days.</p>}
        </details>
      </RuleCard>)}</div>}
    {test && <GateTest gate={test} draft={!!draft} onClose={() => setTest(null)} catalog={catalog} />}
  </div>;
}
