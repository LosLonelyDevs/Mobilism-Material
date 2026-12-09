import { useEffect, useRef, useState } from 'react';
import { Action, Button, Card, Chip, Heading, Help, HStack, Icon, Link, Modal, TextPairing, VStack } from './ui';
import { RuleCard, RuleEditor } from './rule-workspace';

const dateLabel = value => new Date(value).toLocaleString(undefined, { dateStyle: 'medium', timeStyle: 'short' });
const scheduleLabel = notice => [notice.startsAt ? `From ${dateLabel(notice.startsAt)}` : '', notice.endsAt ? `Until ${dateLabel(notice.endsAt)}` : ''].filter(Boolean).join(' · ') || 'Any time';

function NoticePreview({ notice, catalog, onEdit, onEnable, onTest, busy }) {
  return <RuleCard title={notice.title} type={{ notice: 'Notice', update: 'Update reminder', required: 'Required update' }[notice.mode]}
    message={<>{notice.message}{notice.linkUrl && <> <Link href={notice.linkUrl} target="_blank" rel="noopener noreferrer">{notice.linkText}</Link></>}</>}
    audience={notice.audience} catalog={catalog} enabled={notice.enabled} busy={busy} onEdit={onEdit} onTest={onTest} onEnable={onEnable}>
      <span>{scheduleLabel(notice)}</span>
      <HStack gap={8} style={{ flexWrap: 'wrap' }}><Chip size="small" label={notice.mode === 'required' ? 'Until updated' : { once: 'Once', launch: 'Each app launch', always: 'Each foreground visit' }[notice.frequency]} />{notice.deviceNotification && <Chip size="small" label="Device notification" />}</HStack>
  </RuleCard>;
}

export default function NoticeWorkspace({ config, catalog, usernames, freshNotice, Editor, onSave, onTest, onDirtyChange, busy }) {
  const [editor, setEditor] = useState(null), [confirmDelete, setConfirmDelete] = useState(false);
  const heading = useRef(null), returnToList = useRef(false);
  const original = editor?.id ? config.notices.find(notice => notice.id === editor.id) : null;
  const dirty = !!editor && (!original || JSON.stringify(editor.notice) !== JSON.stringify(original) || editor.position !== config.notices.indexOf(original));
  useEffect(() => { onDirtyChange(dirty); return () => onDirtyChange(false); }, [dirty, onDirtyChange]);
  useEffect(() => {
    if (!editor && returnToList.current) {
      heading.current?.focus();
      heading.current?.scrollIntoView({ block: 'start' });
      returnToList.current = false;
    }
  }, [editor]);
  function close() { returnToList.current = true; setEditor(null); setConfirmDelete(false); }
  function save() {
    const notice = { ...editor.notice, enabled: original?.enabled ?? false };
    const notices = config.notices.filter(item => item.id !== editor.id);
    notices.splice(Math.min(editor.position, notices.length), 0, notice);
    onSave(notices, close);
  }
  if (editor) return <RuleEditor type="notice" editing={!!original} dirty={dirty} busy={busy} onClose={close} onSave={save}
    onTest={() => onTest({ ...editor.notice, enabled: true })} actions={original && <><Action icon="trash" label="Delete notice" disabled={busy} onClick={() => setConfirmDelete(true)} /><Action icon="up" label="Move notice up" disabled={busy || editor.position === 0} onClick={() => setEditor(old => ({ ...old, position: old.position - 1 }))} /><Action icon="down" label="Move notice down" disabled={busy || editor.position >= config.notices.length - 1} onClick={() => setEditor(old => ({ ...old, position: old.position + 1 }))} /></>}>
    <Editor notice={editor.notice} onChange={notice => setEditor(old => ({ ...old, notice }))} usernames={usernames} catalog={catalog} />
    <Modal open={confirmDelete} onClose={() => setConfirmDelete(false)} title="Delete this notice?" size="small" footer={<><Button onClick={() => setConfirmDelete(false)}>Keep notice</Button><Button variant="danger" disabled={busy} onClick={() => onSave(config.notices.filter(notice => notice.id !== editor.id), close)}>Delete notice</Button></>}>This removes the notice from the app on its next successful check.</Modal>
  </RuleEditor>;
  return <>
    <div className="workspace-heading" ref={heading} tabIndex={-1}><HStack gap={6}><TextPairing title="In-app notices" /><Help label="Notice priority">Required updates take priority. Other notices appear in the order shown. New notices stay disabled until you enable them here.</Help></HStack><Button disabled={busy || config.notices.length >= 10} onClick={() => setEditor({ id: null, notice: freshNotice(), position: config.notices.length })}><Icon name="plus" size={17} /> Add notice</Button></div>
    {config.notices.length ? <VStack gap={16} style={{ alignItems: 'stretch' }}>{config.notices.map((notice, index) => <NoticePreview key={notice.id} notice={notice} catalog={catalog} busy={busy}
      onEdit={() => setEditor({ id: notice.id, notice: structuredClone(notice), position: index })} onTest={() => onTest(notice)}
      onEnable={enabled => onSave(config.notices.map(item => item.id === notice.id ? { ...item, enabled } : item))} />)}</VStack> :
      <Card style={{ borderStyle: 'dashed', borderRadius: 24 }}><div className="empty-notices"><span className="destination-icon"><Icon name="controls" size={26} /></span><Heading level={2}>No notices yet</Heading><Button variant="filled" onClick={() => setEditor({ id: null, notice: freshNotice(), position: 0 })}>Create a notice</Button></div></Card>}
  </>;
}
