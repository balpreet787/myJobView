import { useEffect, useMemo, useState, type ReactNode } from 'react';
import { api, type JobPatch } from '../api';
import type { Job, LocType } from '../types';
import { LOC_LABEL, useStored } from '../util';
import { DEFAULT_CRITERIA, inCriteria, type Criteria } from './TodayTab';

type View = 'map' | 'list' | 'charts';
const LOC_COLOR: Record<LocType, string> = { vancouver: 'var(--loc1)', 'remote-canada': 'var(--loc2)', bc: 'var(--loc4)', canada: 'var(--loc3)' };
const SKILL_SPLIT = 0.75;

const LEVEL_YEARS: Record<string, number> = { intern: 0, new_grad: 0, junior: 1, intermediate: 3, unspecified: 2, senior: 5, staff: 7 };
const yearsOf = (j: Job) => j.min_years ?? LEVEL_YEARS[j.level ?? 'unspecified'] ?? 2;

function zone(skill: number, years: number, mine: number): [string, string] {
  if (skill >= SKILL_SPLIT && years <= mine) return ['Sweet spot · apply now', 'var(--good-text)'];
  if (skill >= SKILL_SPLIT) return ['Stretch · apply anyway', 'var(--stretch-text)'];
  if (years <= mine) return ['Learn a skill first', 'var(--warn-text)'];
  return ['Long shot', 'var(--muted)'];
}

export default function ExploreTab({ jobs, onOpen, onPatch, list, charts }: {
  jobs: Job[] | null;
  onOpen: (id: number, ids?: number[]) => void;
  onPatch: (id: number, p: JobPatch) => Promise<unknown>;
  list: ReactNode;
  charts: ReactNode;
}) {
  const [view, setView] = useStored<View>('explore.view', 'map');
  const [crit] = useStored<Criteria>('crit', DEFAULT_CRITERIA);
  const [mine, setMine] = useState(2);
  const [sel, setSel] = useState<number | null>(null);
  const [skill, setSkill] = useState<string | null>(null);
  useEffect(() => { api.profile().then(p => setMine(p.profile.yearsExperience ?? 2)).catch(() => {}); }, []);

  // Everything in your criteria you haven't hidden, decided or not.
  const pool = useMemo(() => (jobs ?? []).filter(j => j.status !== 'hidden' && inCriteria(j, crit)), [jobs, crit]);
  const undecided = pool.filter(j => j.status === 'new');

  const gaps = useMemo(() => {
    const count = new Map<string, number>(), unlock = new Map<string, number>();
    for (const j of undecided) {
      const miss = j.summary?.missingRequired ?? [];
      miss.forEach(s => count.set(s, (count.get(s) ?? 0) + 1));
      if (j.verdict === 'maybe' && miss.length === 1) unlock.set(miss[0], (unlock.get(miss[0]) ?? 0) + 1);
    }
    return [...count.entries()].sort((a, b) => b[1] - a[1]).slice(0, 10).map(([n, c]) => ({ n, c, u: unlock.get(n) ?? 0 }));
  }, [undecided]);

  const dots = useMemo(() => pool.map(j => {
    const s = j.summary?.skillScore ?? 0.6, y = yearsOf(j);
    // Years are whole numbers, so spread each year's jobs across its band instead of stacking them on one line.
    const h = ((j.id * 2654435761) >>> 0) / 4294967296, h2 = ((j.id * 40503 + 17) % 1000) / 1000;
    const step = y <= mine ? 38 / Math.max(1, mine) : 38 / 6;
    const jx = (h2 - 0.5) * 0.02, jy = (h - 0.5) * step * 0.85;
    const sx = Math.max(0.4, Math.min(1, s + jx));
    const left = sx < SKILL_SPLIT ? ((sx - 0.4) / (SKILL_SPLIT - 0.4)) * 50 : 50 + ((sx - SKILL_SPLIT) / (1 - SKILL_SPLIT)) * 50;
    const bottom = y <= mine ? 6 + (mine ? y / mine : 0) * 38 : 56 + (Math.min(y - mine, 6) / 6) * 38;
    return { j, s, y, left: Math.max(1.5, Math.min(98.5, left)), bottom: Math.max(3, Math.min(97, bottom + jy)) };
  }), [pool, mine]);

  const selected = dots.find(d => d.j.id === sel) ?? null;
  const zoneCounts = useMemo(() => {
    const c: Record<string, number> = {};
    dots.forEach(d => { const z = zone(d.s, d.y, mine)[0]; c[z] = (c[z] ?? 0) + 1; });
    return c;
  }, [dots, mine]);
  const quad = (name: string, cls: string, sub: string) => (
    <div className={`quad ${cls}`}><b>{name}</b><span>{zoneCounts[name] ?? 0} jobs · {sub}</span></div>
  );

  return (
    <section className="explore">
      <div className="subtabs" role="tablist" aria-label="Explore views">
        {([['map', 'Fit map'], ['list', 'All jobs'], ['charts', 'Charts']] as [View, string][]).map(([v, l]) => (
          <button key={v} role="tab" aria-selected={view === v} className={view === v ? 'on' : ''} onClick={() => setView(v)}>{l}</button>
        ))}
      </div>

      {view === 'list' && list}
      {view === 'charts' && charts}
      {view === 'map' && (
        <>
          <div className="explore-head">
            <h2 className="display">{jobs ? `Where you stand against ${pool.length} matches` : 'Loading jobs…'}</h2>
            <p>Each dot is a job in your criteria. Right means more of its skills are on your resume; up means it asks for more years than your {mine}. Click a dot to see it.</p>
          </div>
          <div className="explore-grid">
            <div className="fitmap-wrap">
              <div className="fitmap" role="group" aria-label="Fit map">
                <div className="quads" aria-hidden>
                  {quad('Long shot', 'long', 'more years and skills')}
                  {quad('Stretch · apply anyway', 'stretch', 'you have the skills, they ask for more years')}
                  {quad('Learn a skill first', 'learn', 'right level, missing requirements')}
                  {quad('Sweet spot · apply now', 'sweet', 'your level, your skills')}
                </div>
                {dots.map(d => {
                  const dim = skill != null && !(d.j.summary?.missingRequired ?? []).includes(skill);
                  const color = d.j.location_type ? LOC_COLOR[d.j.location_type] : 'var(--neutral)';
                  return (
                    <button key={d.j.id} className={`dot ${d.j.id === sel ? 'on' : ''} ${d.j.salary ? '' : 'hollow'} ${dim ? 'dim' : ''} ${d.j.status !== 'new' ? 'tracked' : ''}`}
                      style={{ left: `${d.left}%`, bottom: `${d.bottom}%`, background: d.j.salary ? color : 'var(--panel)', borderColor: color }}
                      title={`${d.j.company}: ${d.j.title}`} aria-label={`${d.j.company}: ${d.j.title}`} onClick={() => setSel(d.j.id)} />
                  );
                })}
                <div className="yaxis" aria-hidden><span>{mine + 6}+ yrs</span><span>your {mine} yrs</span><span>0 yrs</span></div>
              </div>
              <div className="xaxis" aria-hidden><span>40% of its skills</span><span>{Math.round(SKILL_SPLIT * 100)}%</span><span>100% →</span></div>
              <div className="legend">
                {(Object.keys(LOC_COLOR) as LocType[]).filter(l => crit.locs.includes(l)).map(l => (
                  <span key={l}><i style={{ background: LOC_COLOR[l] }} />{LOC_LABEL[l]}</span>
                ))}
                <span><i className="hollow" />No salary listed</span>
                <span><i className="ringed" />Already tracked</span>
                {skill && <button className="linkish" onClick={() => setSkill(null)}>Showing jobs missing {skill} · clear</button>}
              </div>
            </div>

            <aside className="rail">
              <section className="rail-card" aria-live="polite">
                {selected ? (() => {
                  const [z, zc] = zone(selected.s, selected.y, mine);
                  const j = selected.j;
                  return (
                    <>
                      <h3 style={{ color: zc }}>{z}</h3>
                      <p className="display big">{j.title}</p>
                      <p className="sub">{j.company} · {j.location_type ? LOC_LABEL[j.location_type] : ''} · {j.salary ?? 'no salary listed'}</p>
                      <p>Has {Math.round(selected.s * 100)}% of its skills · asks for {selected.y ? `${selected.y}+ years` : 'no minimum years'} (you have {mine}) · score {j.score}</p>
                      <div className="row">
                        <button className="btn primary" onClick={() => onOpen(j.id, dots.map(d => d.j.id))}>Details</button>
                        {j.status === 'new' && <button className="btn" onClick={() => onPatch(j.id, { status: 'saved' })}>Save</button>}
                        {j.status !== 'new' && <span className="tag">{j.status}</span>}
                        <a className="btn" href={j.url} target="_blank" rel="noopener noreferrer">Open posting ↗</a>
                      </div>
                    </>
                  );
                })() : <p className="sub">Click any dot to see the job here.</p>}
              </section>

              <section className="rail-card">
                <h3>Skills holding you back</h3>
                <p className="sub">How many undecided matches list each as required. Amber: how many Maybes would become Apply if it were the only gap you closed. Click one to light those jobs up on the map.</p>
                {gaps.map(g => (
                  <button key={g.n} className={`gap ${skill === g.n ? 'on' : ''}`} onClick={() => setSkill(skill === g.n ? null : g.n)} aria-pressed={skill === g.n}>
                    <span className="gn">{g.n}</span>
                    <span className="gbar"><i style={{ width: `${(100 * g.c) / (gaps[0]?.c || 1)}%` }} /></span>
                    <span className="gc">{g.c}</span>
                    {g.u > 0 && <span className="gu">+{g.u} would move to Apply</span>}
                  </button>
                ))}
                {gaps.length === 0 && <p className="sub">No missing requirements found.</p>}
              </section>
            </aside>
          </div>
        </>
      )}
    </section>
  );
}
