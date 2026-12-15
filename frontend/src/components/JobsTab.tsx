import { useEffect, useMemo, useRef, useState } from 'react';
import type { JobPatch } from '../api';
import type { Job, Level, LocType, Verdict } from '../types';
import { LEVEL_LABEL, LOC_LABEL, postedInfo, today, useStored } from '../util';
import { Chips, NoLayoffsTag, Score, StatusSelect } from './Common';

const PAGE = 100;
type Kpi = 'apply' | 'maybe' | 'new' | 'applied' | 'interview' | 'due';
const TARGET_LEVELS: Level[] = ['new_grad', 'junior', 'intermediate', 'unspecified'];
type StatusFilter = 'untracked' | 'all' | 'saved' | 'applied' | 'interview' | 'offer' | 'rejected' | 'hidden';
type Sort = 'score' | 'posted' | 'company';

const VERDICTS: { v: Verdict; label: string }[] = [{ v: 'apply', label: 'Apply' }, { v: 'maybe', label: 'Maybe' }, { v: 'skip', label: 'Skip' }];
const LEVELS: { v: Level; label: string }[] = (['new_grad', 'junior', 'intermediate', 'unspecified', 'intern', 'senior', 'staff'] as Level[])
  .map(v => ({ v, label: LEVEL_LABEL[v] }));
const LOCS: { v: LocType; label: string; title?: string }[] = [
  { v: 'vancouver', label: LOC_LABEL.vancouver },
  { v: 'remote-canada', label: LOC_LABEL['remote-canada'] },
  { v: 'bc', label: LOC_LABEL.bc },
  { v: 'canada', label: LOC_LABEL.canada, title: 'On-site elsewhere in Canada. Only kept for big employers (CA-wide on the Companies tab).' },
];

export default function JobsTab({ jobs, error, baseline, onOpen, onPatch }: {
  jobs: Job[] | null;
  error: string | null;
  baseline: string | null;
  onOpen: (id: number) => void;
  onPatch: (id: number, p: JobPatch) => Promise<unknown>;
}) {
  const [q, setQ] = useState('');
  const [verdicts, setVerdicts] = useStored<Verdict[]>('f.verdict', ['apply', 'maybe']);
  const [levels, setLevels] = useStored<Level[]>('f.level', ['new_grad', 'junior', 'intermediate', 'unspecified']);
  const [locs, setLocs] = useStored<LocType[]>('f.loc', ['vancouver', 'remote-canada', 'bc', 'canada']);
  const [status, setStatus] = useStored<StatusFilter>('f.status', 'untracked');
  const [sort, setSort] = useStored<Sort>('f.sort', 'score');
  const [onlyNew, setOnlyNew] = useState(false);
  const [onlyStar, setOnlyStar] = useState(false);
  const [onlyDue, setOnlyDue] = useState(false);
  const [picked, setPicked] = useState<Kpi | null>(null);
  const [shown, setShown] = useState(PAGE);

  // No visit baseline yet (first visit): "new" means found in the last 24 hours, matching the card.
  const isNew = (j: Job) => baseline ? j.first_seen > baseline : Date.now() - new Date(j.first_seen).getTime() < 864e5;
  const t = today();
  const isDue = (j: Job) => !!j.follow_up && j.follow_up <= t && ['saved', 'applied', 'interview'].includes(j.status);

  /** A summary card was clicked: set the filters so the list shows exactly what that card counts. */
  const pick = (k: Kpi) => {
    const allLocs = LOCS.map(o => o.v), allLevels = LEVELS.map(o => o.v);
    setQ(''); setOnlyStar(false); setOnlyNew(false); setOnlyDue(false);
    if (k === 'apply' || k === 'maybe') {
      setStatus('untracked'); setVerdicts([k]); setLevels(TARGET_LEVELS); setLocs(allLocs); setSort('score');
    } else if (k === 'new') {
      setStatus('untracked'); setVerdicts(['apply', 'maybe', 'skip']); setLevels(allLevels); setLocs(allLocs); setOnlyNew(true); setSort('score');
    } else if (k === 'applied' || k === 'interview') {
      setStatus(k);
    } else {
      setStatus('all'); setOnlyDue(true);
    }
    setPicked(k);
  };
  const usesChips = status === 'untracked' || status === 'all';

  const list = useMemo(() => {
    if (!jobs) return [];
    const words = q.trim().toLowerCase().split(/\s+/).filter(Boolean);
    const out = jobs.filter(j => {
      if (status === 'untracked') { if (j.status !== 'new' || !j.active) return false; }
      else if (status !== 'all' && j.status !== status) return false;
      if (usesChips) {
        if (!verdicts.includes(j.verdict ?? 'skip')) return false;
        if (!levels.includes(j.level ?? 'unspecified')) return false;
        if (!j.location_type || !locs.includes(j.location_type)) return false;
      }
      if (onlyNew && !isNew(j)) return false;
      if (onlyStar && !j.starred) return false;
      if (onlyDue && !isDue(j)) return false;
      if (words.length) {
        const hay = [j.title, j.company, j.location, ...(j.summary?.reasons ?? [])].join(' ').toLowerCase();
        if (!words.every(w => hay.includes(w))) return false;
      }
      return true;
    });
    const score = (j: Job) => j.score ?? -1;
    if (sort === 'posted') out.sort((a, b) => postedInfo(b).sort - postedInfo(a).sort || score(b) - score(a));
    else if (sort === 'company') out.sort((a, b) => a.company.localeCompare(b.company) || score(b) - score(a));
    else out.sort((a, b) => score(b) - score(a));
    return out;
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [jobs, q, verdicts, levels, locs, status, sort, onlyNew, onlyStar, onlyDue, baseline]);

  // Back to the first page whenever the filters change.
  useEffect(() => setShown(PAGE), [q, verdicts, levels, locs, status, sort, onlyNew, onlyStar, onlyDue]);
  // Changing a filter by hand un-highlights the card that set them (the click itself sets them all at once).
  const filterKey = JSON.stringify([q, verdicts, levels, locs, status, onlyNew, onlyStar, onlyDue]);
  const pickedKey = useRef<string | null>(null);
  useEffect(() => {
    if (picked && pickedKey.current === null) { pickedKey.current = filterKey; return; }
    if (picked && filterKey !== pickedKey.current) { setPicked(null); pickedKey.current = null; }
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [filterKey, picked]);

  return (
    <section>
      <Kpis jobs={jobs ?? []} isNew={isNew} isDue={isDue} hasBaseline={!!baseline} picked={picked} onPick={k => { if (k !== picked) pickedKey.current = null; pick(k); }} />
      <div className="filters">
        <input type="search" value={q} onChange={e => setQ(e.target.value)} placeholder="Search title, company, location, skill…" aria-label="Search jobs" />
        <Chips label="Verdict" options={VERDICTS} value={verdicts} onChange={setVerdicts} />
        <Chips label="Level" options={LEVELS} value={levels} onChange={setLevels} />
        <Chips label="Where" options={LOCS} value={locs} onChange={setLocs} />
        <div className="row">
          <select value={status} onChange={e => setStatus(e.target.value as StatusFilter)} aria-label="Status filter">
            <option value="untracked">Not tracked yet</option>
            <option value="all">All statuses</option>
            <option value="saved">Saved</option>
            <option value="applied">Applied</option>
            <option value="interview">Interview</option>
            <option value="offer">Offer</option>
            <option value="rejected">Rejected</option>
            <option value="hidden">Hidden</option>
          </select>
          <select value={sort} onChange={e => setSort(e.target.value as Sort)} aria-label="Sort">
            <option value="score">Best match</option>
            <option value="posted">Newest posting</option>
            <option value="company">Company A–Z</option>
          </select>
          <label className="toggle"><input type="checkbox" checked={onlyNew} onChange={e => setOnlyNew(e.target.checked)} /> New since last visit</label>
          <label className="toggle"><input type="checkbox" checked={onlyStar} onChange={e => setOnlyStar(e.target.checked)} /> Starred</label>
          <span className="count">{jobs ? `${list.length} of ${jobs.length} jobs` : ''}</span>
        </div>
        {onlyDue && <p className="hint">Showing jobs whose follow-up date has come. <button className="linkish" onClick={() => setOnlyDue(false)}>Show all</button></p>}
        {!usesChips && <p className="hint">Showing every job with this status; the verdict, level and location filters don't apply.</p>}
      </div>

      <div className="table-wrap">
        <table className="jobs">
          <thead>
            <tr>
              <th>Score</th><th>Role</th><th className="hide-sm">Location</th><th className="hide-sm">Level</th>
              <th className="hide-sm">Posted</th><th className="hide-sm">Status</th><th className="hide-sm"><span className="sr">Star</span></th>
            </tr>
          </thead>
          <tbody>
            {list.slice(0, shown).map(j => {
              const p = postedInfo(j);
              const reasons = (j.summary?.reasons ?? []).join(' · ');
              return (
                <tr key={j.id} className={j.active ? '' : 'closed'} onClick={() => onOpen(j.id)}>
                  <td><Score score={j.score} verdict={j.verdict} /></td>
                  <td>
                    <div className="title">
                      {j.title}
                      {isNew(j) && <span className="tag new">NEW</span>}
                      {!j.active && <span className="tag">closed</span>}
                    </div>
                    <div className="meta-line">
                      <b>{j.company}</b>{!!j.company_no_layoffs && <NoLayoffsTag />}
                      <span className="show-sm">{j.location_type ? LOC_LABEL[j.location_type] : ''}</span>
                      <span className="show-sm">{j.level ? LEVEL_LABEL[j.level] : ''}</span>
                      <span className="show-sm" title={p.known ? 'Posting date' : 'The job board gives no posting date; this is when the app first found it'}>
                        {p.known ? `Posted ${p.date}` : `Found ${p.date}`} · {p.ago}
                      </span>
                    </div>
                    <div className="row-controls show-sm-flex" onClick={e => e.stopPropagation()}>
                      <StatusSelect value={j.status} onChange={s => onPatch(j.id, { status: s })} />
                      <StarButton on={!!j.starred} onClick={() => onPatch(j.id, { starred: !j.starred })} />
                    </div>
                    {(reasons || (j.summary?.flags ?? []).length > 0) && (
                      <div className="reasons">
                        {reasons}
                        {(j.summary?.flags ?? []).map(f => <span key={f} className="tag flag">{f}</span>)}
                      </div>
                    )}
                  </td>
                  <td className="hide-sm"><div>{j.location_type ? LOC_LABEL[j.location_type] : ''}</div><div className="sub clip" title={j.location ?? ''}>{j.location}</div></td>
                  <td className="hide-sm">{j.level ? LEVEL_LABEL[j.level] : ''}{j.min_years != null && <div className="sub">{j.min_years}+ yrs</div>}</td>
                  <td className="hide-sm nowrap" title={p.known ? 'Posting date' : 'No posting date from the job board; first found by the app'}>
                    <div>{p.date}</div><div className="sub">{p.known ? `${p.ago} ago` : `found ${p.ago} ago`}</div>
                  </td>
                  <td className="hide-sm" onClick={e => e.stopPropagation()}><StatusSelect value={j.status} onChange={s => onPatch(j.id, { status: s })} /></td>
                  <td className="hide-sm" onClick={e => e.stopPropagation()}>
                    <StarButton on={!!j.starred} onClick={() => onPatch(j.id, { starred: !j.starred })} />
                  </td>
                </tr>
              );
            })}
          </tbody>
        </table>
        {jobs && list.length === 0 && (
          <div className="empty">{jobs.length ? 'No jobs match these filters.' : 'No jobs yet. The first scan runs in the background; watch the progress at the top.'}</div>
        )}
        {!jobs && <div className="empty">{error ? `Couldn't load jobs: ${error}` : 'Loading jobs…'}</div>}
        {list.length > shown && (
          <div className="more">
            <span className="sub">Showing {shown} of {list.length}</span>
            <button className="btn" onClick={() => setShown(s => s + PAGE)}>Show {Math.min(PAGE, list.length - shown)} more</button>
            <button className="btn" onClick={() => setShown(list.length)}>Show all</button>
          </div>
        )}
      </div>
    </section>
  );
}

function Kpis({ jobs, isNew, isDue, hasBaseline, picked, onPick }: {
  jobs: Job[]; isNew: (j: Job) => boolean; isDue: (j: Job) => boolean; hasBaseline: boolean; picked: Kpi | null; onPick: (k: Kpi) => void;
}) {
  const active = jobs.filter(j => j.active);
  const target = active.filter(j => TARGET_LEVELS.includes(j.level ?? 'unspecified'));
  const items: [Kpi, number, string][] = [
    ['apply', target.filter(j => j.verdict === 'apply' && j.status === 'new').length, 'Apply-worthy, not tracked'],
    ['maybe', target.filter(j => j.verdict === 'maybe' && j.status === 'new').length, 'Maybe'],
    ['new', active.filter(j => j.status === 'new' && isNew(j)).length, hasBaseline ? 'New since last visit' : 'New today'],
    ['applied', jobs.filter(j => j.status === 'applied').length, 'Applied'],
    ['interview', jobs.filter(j => j.status === 'interview').length, 'Interviewing'],
    ['due', jobs.filter(isDue).length, 'Follow-ups due'],
  ];
  return (
    <div className="kpis">
      {items.map(([k, n, l]) => (
        <button type="button" className={`kpi ${picked === k ? 'on' : ''}`} key={k} aria-pressed={picked === k}
          title={`Show these ${n} job${n === 1 ? '' : 's'} in the list below`} onClick={() => onPick(k)}>
          <div className="n">{n}</div><div className="l">{l}</div>
        </button>
      ))}
    </div>
  );
}

function StarButton({ on, onClick }: { on: boolean; onClick: () => void }) {
  return <button className={`star ${on ? 'on' : ''}`} aria-label={on ? 'Unstar' : 'Star'} aria-pressed={on} onClick={onClick}>★</button>;
}
