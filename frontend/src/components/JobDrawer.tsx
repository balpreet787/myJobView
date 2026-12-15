import { useEffect, useState } from 'react';
import { api, type JobPatch } from '../api';
import type { JobDetail } from '../types';
import { LEVEL_LABEL, LOC_LABEL, postedInfo } from '../util';
import { Drawer, Score, StatusSelect, NoLayoffsTag } from './Common';

export default function JobDrawer({ id, onClose, onPatch }: {
  id: number;
  onClose: () => void;
  onPatch: (id: number, p: JobPatch) => Promise<JobDetail | undefined>;
}) {
  const [job, setJob] = useState<JobDetail | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [notes, setNotes] = useState('');
  const [followUp, setFollowUp] = useState('');
  const [saved, setSaved] = useState(false);

  useEffect(() => {
    let cancelled = false;
    setJob(null);
    setError(null);
    api.job(id).then(j => {
      if (cancelled) return;
      setJob(j);
      setNotes(j.notes ?? '');
      setFollowUp(j.follow_up ?? '');
    }).catch(e => !cancelled && setError(e instanceof Error ? e.message : String(e)));
    return () => { cancelled = true; };
  }, [id]);

  const patch = async (p: JobPatch) => {
    const updated = await onPatch(id, p);
    if (updated) setJob(updated);
    return updated;
  };

  if (error) return <Drawer onClose={onClose}><p className="hint">Couldn't load this job: {error}</p></Drawer>;
  if (!job) return <Drawer onClose={onClose}><p className="hint">Loading…</p></Drawer>;

  const b = job.breakdown ?? {};
  const sk = b.skills ?? { score: 0 };
  const w = b.weights;
  const comps: [string, number | undefined, number | undefined][] = [
    ['Skills', b.skills?.score, w?.skills],
    ['Experience', b.experience?.score, w?.experience],
    ['Level', b.level?.score, w?.level],
    ['Similarity', b.similarity?.score, w?.similarity],
    ['Location', b.location?.score, w?.location],
  ];
  const p = postedInfo(job);
  const dirty = notes !== (job.notes ?? '') || followUp !== (job.follow_up ?? '');
  const chips = (arr: string[] | undefined, cls: string) => (arr ?? []).map(s => <span key={cls + s} className={`sk ${cls}`}>{s}</span>);
  const noRequired = !(sk.matchedRequired?.length || sk.partialRequired?.length || sk.missingRequired?.length);

  return (
    <Drawer onClose={onClose}>
      <h2>{job.title}</h2>
      <div className="dmeta">
        <b>{job.company}</b>
        {!!job.company_no_layoffs && <NoLayoffsTag />}
        <span>{job.location}</span>
        {job.location_type && <span className="tag">{LOC_LABEL[job.location_type]}</span>}
        {job.level && <span className="tag">{LEVEL_LABEL[job.level]}</span>}
        {job.min_years != null && <span className="tag">{job.min_years}+ yrs</span>}
        {!job.active && <span className="tag err">closed</span>}
      </div>
      <div className="dmeta">
        <span>{p.known ? `Posted ${p.date} (${p.ago} ago)` : `No posting date given · found ${p.date} (${p.ago} ago)`}</span>
        <a className="btn small primary" href={job.url} target="_blank" rel="noopener noreferrer">Open posting ↗</a>
        {['new', 'saved'].includes(job.status) && (
          <button className="btn small" title="Set status to Applied and a follow-up reminder 7 days from today"
            onClick={async () => {
              const d = new Date(Date.now() + 7 * 864e5).toLocaleDateString('en-CA');
              if (await patch({ status: 'applied', followUp: d })) setFollowUp(d);
            }}>✓ Mark applied</button>
        )}
      </div>

      <div className="verdict-line">
        <Score score={job.score} verdict={job.verdict} big />
        <span className="word">{job.verdict ?? ''}</span>
        {(b.flags ?? []).map(f => <span key={f} className="tag flag">{f}</span>)}
      </div>
      {comps.map(([name, s, wt]) => (
        <div className="comp" key={name}>
          <span>{name}</span>
          <span className="track"><span className="fill" style={{ width: `${Math.round((s ?? 0) * 100)}%` }} /></span>
          <span className="v">{Math.round((s ?? 0) * (wt ?? 0))} / {wt ?? 0}</span>
        </div>
      ))}
      {!!b.penalty && <div className="comp"><span>Penalties</span><span /><span className="v">−{b.penalty}</span></div>}
      <p className="hint">
        {(b.reasons ?? []).join(' · ')}
        {b.similarity && ` · similarity via ${b.similarity.method} (${b.similarity.raw})`}
      </p>

      <h4>Required skills</h4>
      <div className="skills-block">
        {chips(sk.matchedRequired, 'have')}{chips(sk.partialRequired, 'part')}{chips(sk.missingRequired, 'miss')}
        {noRequired && <span className="hint">None detected</span>}
      </div>
      {((sk.matchedPreferred?.length ?? 0) + (sk.missingPreferred?.length ?? 0)) > 0 && (
        <>
          <h4>Nice to have</h4>
          <div className="skills-block">{chips(sk.matchedPreferred, 'have')}{chips(sk.missingPreferred, 'pref')}</div>
        </>
      )}
      <p className="legend"><span className="sk have">have</span> <span className="sk part">close substitute</span> <span className="sk miss">missing</span></p>

      <h4>Tracking</h4>
      <div className="track-form">
        <label>Status <StatusSelect value={job.status} onChange={s => patch({ status: s })} /></label>
        <label>Follow up on <input type="date" value={followUp} onChange={e => { setFollowUp(e.target.value); setSaved(false); }} /></label>
        <textarea value={notes} onChange={e => { setNotes(e.target.value); setSaved(false); }} placeholder="Notes: referral, recruiter name, interview dates…" />
      </div>
      <button className="btn primary" disabled={!dirty} onClick={async () => {
        if (await patch({ notes, followUp })) setSaved(true);
      }}>{saved && !dirty ? 'Saved ✓' : 'Save notes'}</button>

      <h4>Posting</h4>
      <div className="desc">{job.description || 'No description'}</div>
    </Drawer>
  );
}
