import { useEffect, useState } from 'react';
import { api } from '../api';
import type { AppStatus, Level, Stats } from '../types';
import { ago, LEVEL_LABEL } from '../util';
import { HBars, VBars } from './Common';

export default function InsightsTab({ status, version }: { status: AppStatus | null; version: number }) {
  const [stats, setStats] = useState<Stats | null>(null);
  const [error, setError] = useState<string | null>(null);

  useEffect(() => {
    let cancelled = false;
    api.stats().then(s => !cancelled && setStats(s)).catch(e => !cancelled && setError(String(e?.message ?? e)));
    return () => { cancelled = true; };
  }, [version]);

  if (error) return <p className="hint">Couldn't load stats: {error}</p>;
  if (!stats) return <p className="hint">Loading…</p>;

  return (
    <section className="grid2">
      <div className="card"><h3>New matching jobs per day</h3><VBars rows={stats.newPerDay} label={r => r.day} value={r => r.n} /></div>
      <div className="card">
        <h3>Skills you're missing most often</h3>
        <p className="hint">Required skills you don't have, counted across new-grad to intermediate jobs. A good list of what to learn next.</p>
        <HBars rows={stats.topMissingSkills} label={r => r.skill} value={r => r.n} />
      </div>
      <div className="card"><h3>Companies with the most Apply matches</h3><HBars rows={stats.topCompanies} label={r => r.name} value={r => r.apply} /></div>
      <div className="card"><h3>Active jobs by level</h3><HBars rows={stats.byLevel} label={r => LEVEL_LABEL[r.level as Level] ?? r.level} value={r => r.n} /></div>
      <div className="card"><h3>Applications per week</h3><VBars rows={stats.appliedPerWeek} label={r => 'week ' + r.week} value={r => r.n} /></div>
      <div className="card">
        <h3>Recent runs</h3>
        {(status?.lastRuns ?? []).length === 0 && <p className="hint">No runs yet.</p>}
        {(status?.lastRuns ?? []).map((r, i) => (
          <p key={i}><b>{r.kind}</b> <span className="sub">{ago(r.ended_at)} ago</span><br /><span className="sub">{r.summary}</span></p>
        ))}
      </div>
    </section>
  );
}
