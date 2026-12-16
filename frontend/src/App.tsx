import { useCallback, useEffect, useMemo, useRef, useState } from 'react';
import { api, type JobPatch } from './api';
import type { AppStatus, Job } from './types';
import { ago, freshPosting, touchVisit, useStored, visitBaseline } from './util';
import { useAction, useToast } from './components/Toast';
import JobsTab, { roleKey } from './components/JobsTab';
import JobDrawer from './components/JobDrawer';
import TrackerTab from './components/TrackerTab';
import TodayTab, { DEFAULT_CRITERIA, inCriteria, type Criteria } from './components/TodayTab';
import ExploreTab from './components/ExploreTab';
import PipelineTab from './components/PipelineTab';
import { PALETTES, usePalette } from './theme';
import InsightsTab from './components/InsightsTab';
import CompaniesTab from './components/CompaniesTab';
import SettingsTab from './components/SettingsTab';

const TABS = [
  ['today', 'Today'], ['explore', 'Explore'], ['pipeline', 'Pipeline'], ['companies', 'Companies'], ['settings', 'Settings'],
] as const;
type Tab = (typeof TABS)[number][0];

// Computed once per page load so NEW badges are stable while you browse.
const BASELINE = visitBaseline();

export default function App() {
  const [storedTab, setTab] = useStored<string>('tab', 'today');
  const tab: Tab = (TABS.some(([id]) => id === storedTab) ? storedTab : 'today') as Tab;
  const [palette, setPalette] = usePalette();
  const [jobs, setJobs] = useState<Job[] | null>(null);
  const [jobsError, setJobsError] = useState<string | null>(null);
  // Tab title shows how many Apply-rated jobs arrived since the last visit, so a background tab tells you when to look.
  useEffect(() => {
    const since = BASELINE ? Date.parse(BASELINE) : Date.now() - 864e5;
    const n = (jobs ?? []).filter(j => j.active && j.status === 'new' && j.verdict === 'apply' && Date.parse(j.first_seen) > since && freshPosting(j)).length;
    document.title = n ? `(${n}) myJobView` : 'myJobView';
  }, [jobs]);
  // The Today tab's badge: undecided Apply-rated roles in your criteria (one per role).
  const [crit] = useStored<Criteria>('crit', DEFAULT_CRITERIA);
  const todayCount = useMemo(() => new Set((jobs ?? []).filter(j => j.status === 'new' && j.verdict === 'apply' && inCriteria(j, crit)).map(roleKey)).size, [jobs, crit]);
  const [openJobId, setOpenJobId] = useState<number | null>(null);
  // The list the drawer was opened from, so it can step to the previous/next job.
  const [openList, setOpenList] = useState<number[]>([]);
  const openJob = useCallback((id: number, ids?: number[]) => { setOpenJobId(id); setOpenList(ids ?? []); }, []);
  const [status, setStatus] = useState<AppStatus | null>(null);
  const [serverDown, setServerDown] = useState(false);
  const [dataVersion, setDataVersion] = useState(0); // bumps when a background task finishes
  const act = useAction();
  const toast = useToast();

  const loadJobs = useCallback(async () => {
    try {
      setJobs(await api.jobs());
      setJobsError(null);
    } catch (e) {
      setJobsError(e instanceof Error ? e.message : String(e));
    }
  }, []);
  useEffect(() => { loadJobs(); }, [loadJobs, dataVersion]);

  // Poll background task status: every 2s while a task runs, every 15s otherwise.
  // Jobs reload whenever the server reports a run finished since the last check. That also catches runs that
  // started and ended between two polls (scheduled runs, runs started elsewhere, a hidden tab polling rarely).
  const wasBusy = useRef(false);
  const lastFinished = useRef<string | null | undefined>(undefined);
  useEffect(() => {
    let timer: number;
    let cancelled = false;
    const poll = async () => {
      let busy = false;
      try {
        const s = await api.status();
        if (cancelled) return;
        setStatus(s);
        setServerDown(false);
        busy = !!s.task;
        const finishedNew = lastFinished.current !== undefined && s.lastFinished !== lastFinished.current;
        if ((wasBusy.current && !busy) || finishedNew) {
          setDataVersion(v => v + 1);
          // Say so: a reload that keeps the same rows is otherwise invisible.
          const task = (s.lastFinished ?? '').split(' @')[0] || 'background run';
          const added = /\((\d+) new\)/.exec(s.lastSummary ?? '')?.[1];
          toast(`Jobs updated: ${task} finished${added ? ` · ${added} new` : ''}`, 'ok', 8000);
        }
        wasBusy.current = busy;
        lastFinished.current = s.lastFinished;
        touchVisit();
      } catch {
        if (!cancelled) setServerDown(true);
      }
      if (!cancelled) timer = window.setTimeout(poll, busy ? 2000 : 15000);
    };
    poll();
    const kick = () => { clearTimeout(timer); poll(); };
    // Coming back to the tab: check right away instead of waiting out a throttled timer.
    const onVisible = () => { if (document.visibilityState === 'visible') kick(); };
    window.addEventListener('mjv:poll', kick);
    document.addEventListener('visibilitychange', onVisible);
    return () => {
      cancelled = true; clearTimeout(timer);
      window.removeEventListener('mjv:poll', kick);
      document.removeEventListener('visibilitychange', onVisible);
    };
  }, []);

  /** Update a job on the server and patch the local copy (no full reload). */
  const patchJob = useCallback(async (id: number, patch: JobPatch) => {
    const updated = await act(() => api.updateJob(id, patch));
    if (!updated) return undefined;
    setJobs(js => js?.map(j => j.id === id ? {
      ...j, status: updated.status, starred: updated.starred, notes: updated.notes, follow_up: updated.follow_up, status_at: updated.status_at,
    } : j) ?? js);
    return updated;
  }, [act]);

  return (
    <>
      <header className="topbar">
        <div className="brand display">my<b>Job</b>View</div>
        <nav className="tabs" aria-label="Sections">
          {TABS.map(([id, label]) => (
            <button key={id} className={tab === id ? 'active' : ''} aria-current={tab === id ? 'page' : undefined} onClick={() => setTab(id)}>
              {label}{id === 'today' && todayCount > 0 && <span className="tab-n">{todayCount}</span>}
            </button>
          ))}
        </nav>
        <div className="palettes" role="group" aria-label="Colour palette">
          {PALETTES.map(p => (
            <button key={p.id} className={palette === p.id ? 'on' : ''} aria-pressed={palette === p.id} title={p.label} aria-label={`${p.label} palette`}
              onClick={() => setPalette(p.id)} style={{ background: `linear-gradient(135deg, ${p.swatch[0]} 50%, ${p.swatch[1]} 50%)` }} />
          ))}
        </div>
        <TaskStatus status={status} serverDown={serverDown}
          onRefresh={() => act(() => api.run('refresh'), 'Job search started').then(r => { if (r) pollNow(); })} />
      </header>
      <main>
        {tab === 'today' && <TodayTab jobs={jobs} onOpen={openJob} onPatch={patchJob} keysActive={openJobId == null} onGo={setTab} />}
        {tab === 'explore' && <ExploreTab jobs={jobs} onOpen={openJob} onPatch={patchJob}
          list={<JobsTab jobs={jobs} error={jobsError} baseline={BASELINE} onOpen={openJob} onPatch={patchJob} keysActive={openJobId == null} />}
          charts={<InsightsTab status={status} version={dataVersion} />} />}
        {tab === 'pipeline' && <PipelineTab jobs={jobs ?? []} onOpen={openJob} onPatch={patchJob}
          board={<TrackerTab jobs={jobs ?? []} onOpen={id => openJob(id)} onPatch={patchJob} />} />}
        {tab === 'companies' && <CompaniesTab version={dataVersion} />}
        {tab === 'settings' && <SettingsTab />}
      </main>
      {openJobId != null && (() => {
        const i = openList.indexOf(openJobId);
        const go = (d: number) => { const n = openList[i + d]; if (n != null) setOpenJobId(n); };
        return <JobDrawer id={openJobId} onClose={() => setOpenJobId(null)} onPatch={patchJob}
          onDocs={docId => setJobs(js => js?.map(j => j.id === docId ? { ...j, has_docs: 1 } : j) ?? js)}
          pos={i >= 0 ? { index: i, total: openList.length } : undefined} onPrev={i > 0 ? () => go(-1) : undefined}
          onNext={i >= 0 && i < openList.length - 1 ? () => go(1) : undefined} />;
      })()}
    </>
  );
}

function TaskStatus({ status, serverDown, onRefresh }: { status: AppStatus | null; serverDown: boolean; onRefresh: () => void }) {
  if (serverDown) return <div className="task err">Server not reachable. Is the Java app running?</div>;
  if (!status) return <div className="task" />;
  if (status.task) {
    const pct = status.total ? Math.min(100, Math.round((100 * status.done) / status.total)) : 0;
    return (
      <div className="task" title={status.message ?? status.task}>
        <span className="spin" />
        <span className="task-msg">{status.message || status.task}{status.total ? ` · ${Math.min(status.done, status.total)}/${status.total}` : ''}</span>
        <span className="bar"><i style={{ width: `${pct}%` }} /></span>
      </div>
    );
  }
  const last = status.lastFinished?.split(' @ ')[1];
  return (
    <div className="task">
      <span>{status.activeJobs} active jobs · {status.companiesWithBoard}/{status.companies} companies with a job board</span>
      <button className="btn small primary" onClick={onRefresh}
        title={`Pull new jobs from every company's job board now (also runs every 6 hours).${last ? ` Last run finished ${ago(last)} ago.` : ''}`}>
        ↻ Refresh jobs
      </button>
    </div>
  );
}

/** Lets any component ask for an immediate status poll (after starting a task). */
export const pollNow = () => window.dispatchEvent(new Event('mjv:poll'));
