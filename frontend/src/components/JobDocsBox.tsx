import { useEffect, useRef, useState } from 'react';
import { api } from '../api';
import type { JobDocs } from '../types';

const SLOTS = [['resume', 'Resume'], ['cover', 'Cover letter']] as const;
const ACCEPT = '.pdf,.doc,.docx,.pages,.odt,.rtf,.txt,.md';
const kb = (n: number) => (n > 1e6 ? `${(n / 1e6).toFixed(1)} MB` : `${Math.max(1, Math.round(n / 1e3))} KB`);

/** The resume and cover letter you sent for this job, saved in its own folder with a copy of the posting. */
export default function JobDocsBox({ jobId, onSaved }: { jobId: number; onSaved?: () => void }) {
  const [docs, setDocs] = useState<JobDocs | null>(null);
  const [busy, setBusy] = useState<string | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [over, setOver] = useState<string | null>(null);
  const inputs = useRef<Record<string, HTMLInputElement | null>>({});

  useEffect(() => {
    let off = false;
    setDocs(null);
    api.jobDocs(jobId).then(d => !off && setDocs(d)).catch(e => !off && setError(String(e?.message ?? e)));
    return () => { off = true; };
  }, [jobId]);

  const upload = async (kind: 'resume' | 'cover', file?: File | null) => {
    if (!file) return;
    setBusy(kind); setError(null);
    try { setDocs(await api.uploadJobDoc(jobId, kind, file)); onSaved?.(); }
    catch (e) { setError(e instanceof Error ? e.message : String(e)); }
    finally { setBusy(null); }
  };
  const info = docs?.files.find(f => f.kind === 'info');

  return (
    <div className="docs-box">
      <div className="doc-slots">
        {SLOTS.map(([kind, label]) => {
          const f = docs?.files.find(x => x.kind === kind);
          return (
            <div key={kind} className={`doc-slot ${f ? 'has' : ''} ${over === kind ? 'over' : ''}`}
              onDragOver={e => { e.preventDefault(); setOver(kind); }} onDragLeave={() => setOver(null)}
              onDrop={e => { e.preventDefault(); setOver(null); upload(kind, e.dataTransfer.files[0]); }}>
              <input ref={el => { inputs.current[kind] = el; }} type="file" accept={ACCEPT} hidden
                onChange={e => { upload(kind, e.target.files?.[0]); e.target.value = ''; }} />
              <b>{label}</b>
              {f ? (
                <>
                  <a href={api.jobDocUrl(jobId, f.name)} target="_blank" rel="noopener noreferrer" className="doc-name" title={f.name}>{f.name}</a>
                  <span className="sub">{kb(f.size)} · saved {new Date(f.modified).toLocaleDateString('en-CA', { month: 'short', day: 'numeric' })}</span>
                  <button className="linkish" disabled={busy === kind} onClick={() => inputs.current[kind]?.click()}>{busy === kind ? 'Saving…' : 'Replace'}</button>
                </>
              ) : (
                <button className="btn small" disabled={busy === kind || !docs} onClick={() => inputs.current[kind]?.click()}>
                  {busy === kind ? 'Saving…' : 'Upload or drop a file'}
                </button>
              )}
            </div>
          );
        })}
      </div>
      {error && <p className="hint err">{error}</p>}
      {docs?.folder ? (
        <p className="sub doc-folder">
          Saved in <code title={docs.folder}>applications/{docs.folder.split('/').pop()}</code>
          {info && <> with <a href={api.jobDocUrl(jobId, info.name)} target="_blank" rel="noopener noreferrer">a copy of the posting</a></>}
          {' · '}<button className="linkish" onClick={() => api.revealJobDocs(jobId).catch(e => setError(String(e?.message ?? e)))}>Show in Finder</button>
        </p>
      ) : (
        <p className="sub">Files are saved in data/applications/ in a folder named for the company and job, with a text copy of the posting in case it comes down.</p>
      )}
    </div>
  );
}
