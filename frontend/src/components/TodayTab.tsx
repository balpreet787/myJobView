import { useEffect, useMemo, useRef, useState } from 'react';
import type { JobPatch } from '../api';
import type { Job, Level, LocType, Status } from '../types';
import { ageDays, confidenceOf, followUpIn, LEVEL_LABEL, LOC_LABEL, postedInfo, salaryMin, today, typingIn, useStored } from '../util';
import { Chips, NoLayoffsTag } from './Common';
import { roleKey } from './JobsTab';

export interface Criteria { levels: Level[]; locs: LocType[]; minPay: number }
export const DEFAULT_CRITERIA: Criteria = {
  levels: ['new_grad', 'junior', 'intermediate', 'unspecified'],
  locs: ['vancouver', 'remote-canada', 'bc', 'canada'],
  minPay: 0,
};
const LEVEL_OPTS = (['new_grad', 'junior', 'intermediate', 'unspecified', 'intern', 'senior', 'staff'] as Level[]).map(v => ({ v, label: LEVEL_LABEL[v] }));
const LOC_OPTS = (['vancouver', 'remote-canada', 'bc', 'canada'] as LocType[]).map(v => ({ v, label: LOC_LABEL[v] }));
const PAY_OPTS = [0, 60000, 80000, 100000, 120000];

/** Jobs you haven't decided on that fit your standing criteria. */
export function inCriteria(j: Job, c: Criteria): boolean {
  return !!j.active && (j.verdict === 'apply' || j.verdict === 'maybe')
    && c.levels.includes(j.level ?? 'unspecified')
    && !!j.location_type && c.locs.includes(j.location_type)
    && (!c.minPay || salaryMin(j) === 0 || salaryMin(j) >= c.minPay);
}

type Lens = { id: string; label: string; hint: string; test: (j: Job) => boolean };
const LENSES: Lens[] = [
  { id: 'best', label: 'Best for me', hint: 'Apply-rated jobs, best match first', test: j => j.verdict === 'apply' },
  { id: 'fresh', label: 'Fresh this week', hint: 'Posted in the last 7 days', test: j => postedInfo(j).known && ageDays(j) <= 7 },
  { id: 'remote', label: 'Remote', hint: 'Remote anywhere in Canada', test: j => j.location_type === 'remote-canada' },
  { id: 'pay', label: '$100k+', hint: 'States a salary starting at $100k or more', test: j => salaryMin(j) >= 100000 },
  { id: 'sure', label: 'Sure bets', hint: 'Apply-rated, and most of the required skills were recognized, so the score is solid', test: j => j.verdict === 'apply' && confidenceOf(j) === 'high' },
  { id: 'maybe', label: 'Worth a look', hint: 'Maybe-rated: partial matches', test: j => j.verdict === 'maybe' },
];
const oneSkillLens = (skill: string): Lens => ({
  id: 'skill:' + skill, label: `Only missing ${skill}`, hint: `Maybe jobs whose one missing requirement is ${skill}`,
  test: j => j.verdict === 'maybe' && (j.summary?.missingRequired ?? []).length === 1 && j.summary?.missingRequired?.[0] === skill,
});

/** Best posting per role (a role posted for several cities is one card), best score first. */
function dedupe(list: Job[]): Job[] {
  const seen = new Set<string>();
  return [...list].sort((a, b) => (b.score ?? 0) - (a.score ?? 0)).filter(j => {
    const k = roleKey(j);
    if (seen.has(k)) return false;
    seen.add(k);
    return true;
  });
}

const ORDER: Level[] = ['intern', 'new_grad', 'junior', 'intermediate', 'senior', 'staff'];
/** "new grad to intermediate" for a run of levels, else a list. */
function levelText(levels: Level[]): string {
  const named = ORDER.filter(l => levels.includes(l));
  if (!named.length) return 'unlabelled levels only';
  const idx = named.map(l => ORDER.indexOf(l));
  const run = idx.every((v, i) => i === 0 || v === idx[i - 1] + 1);
  const words = (l: Level) => LEVEL_LABEL[l].toLowerCase();
  if (named.length === 1) return words(named[0]);
  return run ? `${words(named[0])} to ${words(named[named.length - 1])}` : named.map(words).join(', ');
}
function locText(locs: LocType[]): string {
  const all = locs.includes('vancouver') && locs.includes('bc') && locs.includes('remote-canada');
  if (all && locs.includes('canada')) return 'BC, remote Canada, and on-site Canada-wide at big employers';
  if (all) return 'BC or remote Canada';
  return locs.map(l => LOC_LABEL[l]).join(' or ');
}

type Step = { id: number; prev: Status; kind: 'apply' | 'save' | 'hide' | 'skip' };
const VERB = { apply: 'Applying to', save: 'Saved', hide: 'Passed on', skip: 'Skipped' };
const CONF_LABEL = { high: 'High', medium: 'Medium', low: 'Low' };

export default function TodayTab({ jobs, onOpen, onPatch, keysActive, onGo }: {
  jobs: Job[] | null;
  onOpen: (id: number, ids?: number[]) => void;
  onPatch: (id: number, p: JobPatch) => Promise<unknown>;
  keysActive: boolean;
  onGo: (tab: 'explore' | 'pipeline') => void;
}) {
  const [crit, setCrit] = useStored<Criteria>('crit', DEFAULT_CRITERIA);
  const [lensId, setLensId] = useStored<string>('lens', 'best');
  const [editing, setEditing] = useState(false);
  const [deck, setDeck] = useState<number[] | null>(null);
  const [pos, setPos] = useState(0);
  const [steps, setSteps] = useState<Step[]>([]);

  const pool = useMemo(() => (jobs ?? []).filter(j => j.status === 'new' && inCriteria(j, crit)), [jobs, crit]);
  const byId = useMemo(() => new Map((jobs ?? []).map(j => [j.id, j])), [jobs]);
  const lens = lensId.startsWith('skill:') ? oneSkillLens(lensId.slice(6)) : LENSES.find(l => l.id === lensId) ?? LENSES[0];
  const counts = useMemo(() => Object.fromEntries(LENSES.map(l => [l.id, dedupe(pool.filter(l.test)).length])), [pool]);

  // The deck is a snapshot: deciding on a card doesn't reshuffle the rest. Rebuilt when the view or criteria change.
  const build = () => { setDeck(dedupe(pool.filter(lens.test)).map(j => j.id)); setPos(0); setSteps([]); };
  useEffect(() => { if (jobs) build(); /* eslint-disable-next-line react-hooks/exhaustive-deps */ }, [lensId, crit, jobs == null]);
  const fresh = deck ? dedupe(pool.filter(lens.test)).filter(j => !deck.includes(j.id)).length : 0;

  const ids = deck ?? [];
  const job = pos < ids.length ? byId.get(ids[pos]) : undefined;
  const done = deck != null && pos >= ids.length;

  const decide = (kind: Step['kind']) => {
    if (!job) return;
    setSteps(s => [...s, { id: job.id, prev: job.status, kind }]);
    setPos(p => p + 1);
    if (kind === 'apply') {
      window.open(job.url, '_blank', 'noopener,noreferrer');
      onPatch(job.id, { status: 'applied', followUp: followUpIn(7) });
    } else if (kind === 'save') onPatch(job.id, { status: 'saved' });
    else if (kind === 'hide') onPatch(job.id, { status: 'hidden' });
  };
  const undo = () => {
    const last = steps[steps.length - 1];
    if (!last) return;
    setSteps(s => s.slice(0, -1));
    setPos(p => Math.max(0, p - 1));
    if (last.kind !== 'skip') onPatch(last.id, { status: last.prev, ...(last.kind === 'apply' ? { followUp: '' } : {}) });
  };

  const keys = useRef<(e: KeyboardEvent) => void>(() => {});
  keys.current = e => {
    if (!keysActive || typingIn(e)) return;
    const k = e.key.toLowerCase();
    if (k === 'h') decide('hide');
    else if (k === 's') decide('save');
    else if (k === 'a') decide('apply');
    else if (k === 'j' || e.key === 'ArrowRight') decide('skip');
    else if ((k === 'k' || e.key === 'ArrowLeft') && pos > 0) setPos(p => p - 1);
    else if (k === 'u' || ((e.metaKey || e.ctrlKey) && k === 'z')) undo();
    else if (k === 'o' && job) window.open(job.url, '_blank', 'noopener,noreferrer');
    else if ((k === 'd' || e.key === 'Enter') && job) onOpen(job.id, ids);
    else return;
    e.preventDefault();
  };
  useEffect(() => {
    const h = (e: KeyboardEvent) => keys.current(e);
    document.addEventListener('keydown', h);
    return () => document.removeEventListener('keydown', h);
  }, []);

  // "One skill away": Maybe jobs whose only missing requirement is a single skill.
  const unlocks = useMemo(() => {
    const m = new Map<string, number>();
    for (const j of dedupe(pool.filter(j => j.verdict === 'maybe'))) {
      const miss = j.summary?.missingRequired ?? [];
      if (miss.length === 1) m.set(miss[0], (m.get(miss[0]) ?? 0) + 1);
    }
    return [...m.entries()].sort((a, b) => b[1] - a[1]).slice(0, 3);
  }, [pool]);
  const t = today();
  const due = (jobs ?? []).filter(j => !!j.follow_up && j.follow_up <= t && ['saved', 'applied', 'interview'].includes(j.status))
    .sort((a, b) => (a.follow_up ?? '').localeCompare(b.follow_up ?? ''));

  const statusOf = (id: number) => byId.get(id)?.status;
  const tally = { apply: 0, save: 0, hide: 0 };
  ids.slice(0, pos).forEach(id => { const s = statusOf(id); if (s === 'applied') tally.apply++; else if (s === 'saved') tally.save++; else if (s === 'hidden') tally.hide++; });
  const segColor = (id: number, i: number) => {
    if (i === pos) return 'var(--accent)';
    const s = statusOf(id);
    return s === 'applied' ? 'var(--good)' : s === 'saved' ? 'var(--text)' : s === 'hidden' ? 'var(--neutral)' : i < pos ? 'var(--line)' : 'var(--track)';
  };
  const last = steps[steps.length - 1];
  const lastJob = last ? byId.get(last.id) : undefined;
  const critText = [levelText(crit.levels), locText(crit.locs), crit.minPay ? `$${crit.minPay / 1000}k+ (or unstated)` : 'any pay'];

  return (
    <section className="today">
      <div className="lenses" role="group" aria-label="Views">
        {LENSES.map(l => (
          <button key={l.id} className={`lens ${lens.id === l.id ? 'on' : ''}`} aria-pressed={lens.id === l.id} title={l.hint} onClick={() => setLensId(l.id)}>
            {l.label}<span className="n">{jobs ? counts[l.id] : '…'}</span>
          </button>
        ))}
        {lens.id.startsWith('skill:') && (
          <button className="lens on" aria-pressed onClick={() => setLensId('best')} title="Back to Best for me">{lens.label} <span aria-hidden>✕</span></button>
        )}
      </div>
      <div className="crit">
        <span>Always within:</span>
        {critText.map((c, i) => <span key={i}><b>{c}</b>{i < critText.length - 1 ? ' ·' : ''}</span>)}
        <button className="linkish" onClick={() => setEditing(e => !e)} aria-expanded={editing}>{editing ? 'Done' : 'Edit'}</button>
        {fresh > 0 && <button className="linkish" onClick={build}>{fresh} new since this deck was dealt · deal again</button>}
      </div>
      {editing && (
        <div className="crit-edit">
          <Chips label="Level" options={LEVEL_OPTS} value={crit.levels} onChange={levels => setCrit({ ...crit, levels })} />
          <Chips label="Where" options={LOC_OPTS} value={crit.locs} onChange={locs => setCrit({ ...crit, locs })} />
          <label className="inline">Pay at least{' '}
            <select value={crit.minPay} onChange={e => setCrit({ ...crit, minPay: Number(e.target.value) })}>
              {PAY_OPTS.map(p => <option key={p} value={p}>{p ? `$${p / 1000}k` : 'any'}</option>)}
            </select>
          </label>
          <button className="linkish" onClick={() => setCrit(DEFAULT_CRITERIA)}>Reset</button>
        </div>
      )}

      <div className="today-grid">
        <div className="deck-col">
          <div className="progress">
            <span>{deck == null ? 'Loading…' : done ? `All ${ids.length} done` : `${pos + 1} of ${ids.length} · ${tally.apply} applying · ${tally.save} saved · ${tally.hide} passed`}</span>
            {ids.length > 0 && ids.length <= 60 && (
              <span className="segs" aria-hidden>{ids.map((id, i) => <i key={id} style={{ background: segColor(id, i) }} />)}</span>
            )}
            {ids.length > 60 && <span className="segs" aria-hidden><i style={{ flex: 'none', width: `${(100 * pos) / ids.length}%`, background: 'var(--text)' }} /><i /></span>}
          </div>

          {job && <Card job={job} onDecide={decide} onOpen={() => onOpen(job.id, ids)} />}

          {done && (
            <div className="deck-done">
              <h2 className="display">{ids.length ? 'You’re through this view.' : 'Nothing here right now.'}</h2>
              <p>{ids.length ? `${tally.apply} applying, ${tally.save} saved, ${tally.hide} passed.` : 'No undecided jobs match this view and your criteria.'}</p>
              <div className="row">
                {LENSES.filter(l => l.id !== lens.id && counts[l.id] > 0).slice(0, 3).map(l => (
                  <button key={l.id} className="btn" onClick={() => setLensId(l.id)}>{l.label} · {counts[l.id]}</button>
                ))}
                <button className="btn" onClick={() => onGo('explore')}>Explore everything</button>
              </div>
            </div>
          )}

          {last && lastJob && (
            <div className="undo-bar" role="status">
              <span>{VERB[last.kind]} {lastJob.company} · {lastJob.title}</span>
              <button onClick={undo}>Undo <kbd>U</kbd></button>
            </div>
          )}
        </div>

        <aside className="rail">
          <section className="rail-card">
            <h3>Up next</h3>
            {ids.slice(pos + 1, pos + 5).map(id => byId.get(id)).filter(Boolean).map(j => (
              <button key={j!.id} className="next-item" onClick={() => onOpen(j!.id, ids)}>
                <b>{j!.score}</b>
                <span><span className="t">{j!.title}</span><span className="sub">{j!.company}{j!.salary ? ` · ${j!.salary}` : ''}</span></span>
              </button>
            ))}
            {ids.length - pos <= 1 && <p className="sub">Nothing left in this view.</p>}
          </section>

          {unlocks.length > 0 && (
            <section className="rail-card warm">
              <h3>One skill away</h3>
              <p className="display big">{unlocks[0][0]} is the only thing missing from {unlocks[0][1]} of your Maybe job{unlocks[0][1] === 1 ? '' : 's'}.</p>
              {unlocks.length > 1 && <p>{unlocks.slice(1).map(([s, n]) => `${s} would unlock ${n}`).join(', ')}.</p>}
              <div className="row">
                <button className="btn small" onClick={() => setLensId('skill:' + unlocks[0][0])}>Show those jobs</button>
                <button className="linkish" onClick={() => onGo('explore')}>Every skill gap →</button>
              </div>
            </section>
          )}

          <section className="rail-card">
            <h3>Waiting on you</h3>
            {due.slice(0, 3).map(j => (
              <button key={j.id} className="next-item" onClick={() => onOpen(j.id)}>
                <b className="due">!</b>
                <span><span className="t">{j.company} · follow up</span><span className="sub">{j.title}</span></span>
              </button>
            ))}
            {due.length === 0 && <p className="sub">No follow-ups due. Jobs you apply to here get a reminder 7 days out.</p>}
            <button className="linkish" onClick={() => onGo('pipeline')}>Open Pipeline →</button>
          </section>
        </aside>
      </div>
    </section>
  );
}

function Card({ job, onDecide, onOpen }: { job: Job; onDecide: (k: 'apply' | 'save' | 'hide') => void; onOpen: () => void }) {
  const s = job.summary ?? {};
  const have = s.matchedRequired ?? [], part = s.partialRequired ?? [], miss = s.missingRequired ?? [];
  const req = have.length + part.length + miss.length;
  const conf = confidenceOf(job);
  const confNote = conf === 'low'
    ? 'Few skills recognized in this posting, so the score rests on little evidence. Read it before deciding.'
    : req ? `${req} required skill${req === 1 ? '' : 's'} recognized; you have ${have.length}${part.length ? ` (+${part.length} close)` : ''}`
      : 'Skills recognized across the posting, though it lists no requirements section';
  const p = postedInfo(job);
  const fit = job.score ?? 0;
  return (
    <div className="deck">
      <i className="back b2" aria-hidden /><i className="back b1" aria-hidden />
      <article className="jcard" aria-live="polite">
        <div className="card-meta">
          <b>{job.company}</b>{!!job.company_no_layoffs && <NoLayoffsTag />}
          <span>·</span><span title={job.location ?? ''}>{job.location_type ? LOC_LABEL[job.location_type] : job.location}</span>
          <span>·</span><span>{p.known ? `Posted ${p.ago} ago` : `Found ${p.ago} ago`}</span>
          <span className={`pay ${job.salary ? '' : 'none'}`}>{job.salary ?? 'No salary listed'}</span>
        </div>
        <h2 className="display card-title">{job.title}</h2>
        <div className="meters">
          <div className="meter">
            <div className="mh"><span>Fit</span><b className="display">{fit}</b></div>
            <div className="track"><i style={{ width: `${fit}%`, background: 'var(--text)' }} /></div>
            <p>{job.level ? LEVEL_LABEL[job.level] : ''}{job.min_years != null ? ` · asks ${job.min_years}+ yrs` : ''} · {job.verdict === 'apply' ? 'rated Apply' : 'rated Maybe'}</p>
          </div>
          <div className={`meter conf-${conf}`}>
            <div className="mh"><span>Confidence</span><b className="display">{CONF_LABEL[conf]}</b></div>
            <div className="track"><i style={{ width: conf === 'high' ? '90%' : conf === 'medium' ? '60%' : '20%' }} /></div>
            <p>{confNote}</p>
          </div>
        </div>
        {(s.reasons ?? []).length > 0 && (
          <ul className="why">{(s.reasons ?? []).slice(0, 3).map(r => <li key={r}>{r}</li>)}</ul>
        )}
        <div className="skill-chips">
          {have.slice(0, 8).map(k => <span key={'h' + k} className="sk have">✓ {k}</span>)}
          {have.length < 3 && (s.matchedPreferred ?? []).slice(0, 6).map(k => <span key={'n' + k} className="sk have" title="Nice-to-have skill you have">✓ {k}</span>)}
          {part.slice(0, 3).map(k => <span key={'p' + k} className="sk part">≈ {k}</span>)}
          {miss.slice(0, 5).map(k => <span key={'m' + k} className="sk miss">missing · {k}</span>)}
          {(s.flags ?? []).map(f => <span key={'f' + f} className="sk flag">{f}</span>)}
        </div>
        <div className="actions">
          <button className="act ghost" onClick={() => onDecide('hide')}>Not for me <kbd>H</kbd></button>
          <button className="act line" onClick={() => onDecide('save')}>Save for later <kbd>S</kbd></button>
          <button className="act main" onClick={() => onDecide('apply')} title="Opens the posting, moves it to Pipeline and sets a follow-up 7 days out">I'm applying → <kbd>A</kbd></button>
        </div>
        <div className="card-keys">
          <button className="linkish" onClick={onOpen}>Details <kbd>D</kbd></button>
          <a href={job.url} target="_blank" rel="noopener noreferrer">Open posting ↗ <kbd>O</kbd></a>
          <span>Skip <kbd>J</kbd> · Back <kbd>K</kbd> · Undo <kbd>U</kbd></span>
        </div>
      </article>
    </div>
  );
}
