import { useMemo, type ReactNode } from 'react';
import type { JobPatch } from '../api';
import type { Job, Status } from '../types';
import { fmtDate, followUpIn, STATUS_LABEL, today, useStored } from '../util';
import { StatusSelect } from './Common';

const TRACKED: Status[] = ['saved', 'applied', 'interview', 'offer', 'rejected'];
const DAY = 864e5;
const PAST = 30, FUTURE = 7; // the timeline shows 30 days back and a week ahead
const pos = (daysFromToday: number) => ((PAST + Math.max(-PAST, Math.min(FUTURE, daysFromToday))) / (PAST + FUTURE)) * 100;
const daysAgo = (iso: string | null) => (iso ? Math.max(0, (Date.now() - new Date(iso).getTime()) / DAY) : 0);
const daysUntil = (ymd: string) => Math.round((new Date(ymd + 'T12:00:00').getTime() - Date.now()) / DAY);

type Row = { j: Job; age: number; tone: 'fresh' | 'due' | 'stale' | 'good' | 'closed'; next: string; mark?: { at: number; text: string }; action?: { label: string; run: () => void } };

export default function PipelineTab({ jobs, onOpen, onPatch, board }: {
  jobs: Job[];
  onOpen: (id: number, ids?: number[]) => void;
  onPatch: (id: number, p: JobPatch) => Promise<unknown>;
  board: ReactNode;
}) {
  const [view, setView] = useStored<'timeline' | 'board'>('pipe.view', 'timeline');
  const [goal, setGoal] = useStored<number>('pipe.goal', 5);
  const t = today();

  const rows: Row[] = useMemo(() => jobs.filter(j => TRACKED.includes(j.status)).map((j): Row => {
    const age = daysAgo(j.status_at ?? j.first_seen);
    const due = !!j.follow_up && j.follow_up <= t && ['saved', 'applied', 'interview'].includes(j.status);
    const fu = j.follow_up ? daysUntil(j.follow_up) : null;
    const mark = fu != null && fu <= FUTURE && ['saved', 'applied', 'interview'].includes(j.status)
      ? { at: Math.max(-PAST, fu), text: due ? (fu < 0 ? `Follow-up ${-fu}d overdue` : 'Follow up today') : `Follow up ${fmtDate(j.follow_up)}` } : undefined;
    const open = () => onOpen(j.id);
    if (j.status === 'offer') return { j, age, tone: 'good', next: 'Offer: compare and decide', mark, action: { label: 'Notes', run: open } };
    if (j.status === 'rejected') return { j, age, tone: 'closed', next: 'Closed' };
    if (j.status === 'interview') return { j, age, tone: 'good', next: due ? 'Check in on next steps' : 'Interviewing: keep notes in Details', mark, action: { label: 'Prep notes', run: open } };
    if (j.status === 'saved') return {
      j, age, tone: due || age > 5 ? 'due' : 'fresh', mark,
      next: age > 5 ? `Saved ${Math.round(age)} days ago. Apply while it's fresh` : 'Saved: apply when ready',
      action: { label: 'Apply now', run: () => { window.open(j.url, '_blank', 'noopener,noreferrer'); onPatch(j.id, { status: 'applied', followUp: followUpIn(7) }); } },
    };
    // applied
    if (age > 21 && !due) return { j, age, tone: 'stale', next: `Quiet for ${Math.round(age)} days: one last nudge, or close it`, action: { label: 'Close it', run: () => onPatch(j.id, { status: 'rejected' }) } };
    if (due) return { j, age, tone: 'due', mark, next: 'No reply yet: send a short follow-up', action: { label: 'Done, remind me in 7d', run: () => onPatch(j.id, { followUp: followUpIn(7) }) } };
    return { j, age, tone: 'fresh', mark, next: j.follow_up ? `Follow-up set for ${fmtDate(j.follow_up)}` : 'Waiting to hear back' };
  }).sort((a, b) => {
    const rank = (r: Row) => (r.tone === 'due' ? 0 : r.j.status === 'interview' || r.j.status === 'offer' ? 1 : r.tone === 'fresh' ? 2 : r.tone === 'stale' ? 3 : 4);
    return rank(a) - rank(b) || a.age - b.age;
  }), [jobs, t, onOpen, onPatch]);

  const applied7 = jobs.filter(j => j.status === 'applied' && daysAgo(j.status_at) <= 7).length;
  const sent = jobs.filter(j => ['applied', 'interview', 'offer', 'rejected'].includes(j.status)).length;
  const heard = jobs.filter(j => ['interview', 'offer'].includes(j.status)).length;
  const needs = rows.filter(r => r.tone === 'due').length;
  const nextFu = jobs.filter(j => j.follow_up && j.follow_up >= t && ['saved', 'applied', 'interview'].includes(j.status))
    .sort((a, b) => (a.follow_up ?? '').localeCompare(b.follow_up ?? ''))[0];
  const ids = rows.map(r => r.j.id);

  return (
    <section className="pipeline">
      <div className="subtabs" role="tablist" aria-label="Pipeline views">
        <button role="tab" aria-selected={view === 'timeline'} className={view === 'timeline' ? 'on' : ''} onClick={() => setView('timeline')}>Timeline</button>
        <button role="tab" aria-selected={view === 'board'} className={view === 'board' ? 'on' : ''} onClick={() => setView('board')}>Board</button>
      </div>

      <div className="stats4">
        <div className="stat">
          <h3>This week</h3>
          <p className="display n">{applied7} <span>of {goal} applications</span></p>
          <div className="track"><i style={{ width: `${Math.min(100, (100 * applied7) / Math.max(1, goal))}%` }} /></div>
          <div className="goal">Weekly goal <button className="btn small" aria-label="Lower goal" onClick={() => setGoal(Math.max(1, goal - 1))}>−</button><button className="btn small" aria-label="Raise goal" onClick={() => setGoal(goal + 1)}>+</button></div>
        </div>
        <div className="stat">
          <h3>Heard back</h3>
          <p className="display n">{heard} <span>of {sent} sent</span></p>
          <p className="sub">{sent ? `${Math.round((100 * heard) / sent)}% reached interview or offer` : 'Nothing sent yet'}</p>
        </div>
        <div className={`stat ${needs ? 'warm' : ''}`}>
          <h3>Needs you today</h3>
          <p className="display n">{needs}</p>
          <p className="sub">{needs ? 'Follow-ups due and saved jobs going stale' : 'All caught up'}</p>
        </div>
        <div className="stat">
          <h3>Next follow-up</h3>
          <p className="display n small">{nextFu ? fmtDate(nextFu.follow_up) : '—'}</p>
          <p className="sub">{nextFu ? nextFu.company : 'None scheduled'}</p>
        </div>
      </div>

      {view === 'board' && board}
      {view === 'timeline' && (
        <div className="timeline">
          <div className="tl-row tl-head">
            <span>Application</span>
            <div className="tl-axis"><span style={{ left: 0 }}>30 days ago</span><span style={{ left: `${pos(-14)}%` }}>2 weeks</span><span className="today-label" style={{ left: `${pos(0)}%` }}>Today</span></div>
            <span>Next step</span>
          </div>
          {rows.map(r => (
            <div key={r.j.id} className={`tl-row tone-${r.tone}`}>
              <button className="tl-title" onClick={() => onOpen(r.j.id, ids)}>
                <b>{r.j.title}</b>
                <span className="sub">{r.j.company} · {STATUS_LABEL[r.j.status]}{r.j.has_docs ? ' · 📎 docs' : ''}{r.age >= PAST ? ` · ${Math.round(r.age)} days` : ''}</span>
              </button>
              <div className="tl-track" aria-hidden>
                <i className="tl-today" style={{ left: `${pos(0)}%` }} />
                <i className="tl-bar" style={{ left: `${pos(-r.age)}%`, width: `${pos(0) - pos(-r.age)}%` }} />
                <i className="tl-dot" style={{ left: `${pos(-r.age)}%` }} />
                {r.mark && (() => {
                  // Near either end, grow the label inward so it stays on the track instead of covering the next column.
                  const p = pos(r.mark.at);
                  return <span className={`tl-mark${p > 75 ? ' end' : p < 25 ? ' start' : ''}`} style={{ left: `${p}%` }}>{r.mark.text}</span>;
                })()}
              </div>
              <div className="tl-next">
                <span>{r.next}</span>
                <span className="row">
                  {r.action && <button className="btn small primary" onClick={r.action.run}>{r.action.label}</button>}
                  <StatusSelect value={r.j.status} onChange={s => onPatch(r.j.id, { status: s })} />
                </span>
              </div>
            </div>
          ))}
          {rows.length === 0 && (
            <div className="empty">
              <p className="display big">Nothing tracked yet.</p>
              <p>Jobs you save or apply to from Today land here, each with a follow-up reminder, and age along the timeline until you hear back.</p>
            </div>
          )}
          {rows.length > 0 && <p className="sub">Bars run from when a job entered its status to today: dark while fresh, amber when a follow-up is due, grey after three quiet weeks, green once you're interviewing.</p>}
        </div>
      )}
    </section>
  );
}
