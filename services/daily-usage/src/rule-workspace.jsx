import { Action, Button, Card, Chip, Heading, HStack, Switch, Tooltip } from './ui';
import { audienceSummary } from '../public/notice-editor.js';

export function RuleCard({ title, type, message, metadata, audience, catalog, enabled, busy, canEnable = true,
  onEdit, onEnable, onTest, testLabel, testButtonText, children }) {
  const summary = audience && audienceSummary(audience, catalog.versions);
  return <Card style={{ borderRadius: 20 }}><article className="notice-preview">
    <div className="notice-preview-heading"><div>{type && <Chip size="small" label={type} />}<Heading level={2}>{title}</Heading>{metadata}</div>
      <Action icon="edit" label={`Edit ${title}`} disabled={busy} onClick={onEdit} /></div>
    {message && <p className="notice-preview-message">{message}</p>}
    <div className="notice-preview-details">{summary && <Tooltip content={summary}><span className="notice-summary">{summary}</span></Tooltip>}{children}</div>
    <div className="notice-preview-actions"><Switch label={enabled ? 'Enabled' : 'Disabled'} checked={enabled}
      disabled={busy || !canEnable} onChange={event => onEnable(event.target.checked)} />
      {testButtonText ? <Button size="sm" aria-label={testLabel} onClick={onTest} disabled={busy}>{testButtonText}</Button> :
        <Action icon="eye" label={testLabel || `Test ${title}`} onClick={onTest} disabled={busy} />}</div>
  </article></Card>;
}

export function RuleEditor({ type, editing, dirty, busy, onClose, onSave, onTest, testLabel, actions, children }) {
  return <section className="notice-edit-view">
    <div className="workspace-heading"><HStack gap={10}><Action icon="back" label={`Cancel and return to ${type}s`}
      onClick={onClose} disabled={busy} /><Heading level={2}>{editing ? 'Edit' : 'Create'} {type}</Heading></HStack>
      <Action icon="eye" label={testLabel || `Test this ${type}`} onClick={onTest} disabled={busy} /></div>
    {children}
    <footer className="notice-edit-actions"><HStack gap={8}>{actions}</HStack><HStack gap={8}>
      <Button disabled={busy} onClick={onClose}>Cancel</Button>
      <Button variant="filled" disabled={busy || !dirty} loading={busy} onClick={onSave}>{editing ? 'Save' : 'Create'} {type}</Button>
    </HStack></footer>
  </section>;
}
