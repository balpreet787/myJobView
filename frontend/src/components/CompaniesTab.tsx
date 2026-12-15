import { useCallback, useEffect, useMemo, useState, type FormEvent } from 'react';
import { api } from '../api';
import type { Company } from '../types';
import { ago, ATS_LABEL, boardUrl, SLUG_HINT, useStored } from '../util';
import { Modal, NoLayoffsTag } from './Common';
import { useAction } from './Toast';
import { pollNow } from '../App';

const PAGE = 100;
type Filter = 'all' | 'board' | 'none' | 'nosite' | 'unchecked' | 'error' | 'jobs' | 'cawide' | 'nolayoffs' | 'disabled';

const hasBoard = (c: Company) => !!c.ats && c.ats !== 'none';

/** Why a company has (or has no) job board, as one key. Unsupported systems collapse into one "unsupported" group. */
type Reason = 'board' | 'no-openings' | 'email-only' | 'careers-page-unreadable' | 'unsupported' | 'no-careers-page'
  | 'no-website' | 'bot-check' | 'parked' | 'site-down' | 'not-checked' | 'disabled';

function reasonOf(c: Company): Reason {
  if (!c.enabled) return 'disabled';
  if (hasBoard(c)) return 'board';
  if (!c.domain) return 'no-website';
  const s = c.board_status ?? '';
  if (s.startsWith('unsupported:')) return 'unsupported';
  if (['no-openings', 'email-only', 'careers-page-unreadable', 'no-careers-page', 'bot-check', 'parked', 'site-down'].includes(s)) return s as Reason;
  return 'not-checked';
}

const REASONS: { key: Reason; label: string; help: string }[] = [
  { key: 'board', label: 'Job board', help: 'We read its jobs' },
  { key: 'no-openings', label: 'Says no openings', help: 'Careers page says there are no open roles right now' },
  { key: 'email-only', label: 'Email resume', help: 'Careers page only asks you to email a resume' },
  { key: 'unsupported', label: 'Unsupported system', help: 'Uses a job system the app can’t read yet (named on the row)' },
  { key: 'careers-page-unreadable', label: 'Careers page, no jobs read', help: 'Has a careers page but no job list we could read; worth a look' },
  { key: 'no-careers-page', label: 'No careers page', help: 'Website has no careers or jobs page' },
  { key: 'no-website', label: 'No website', help: 'No website on file and none found' },
  { key: 'bot-check', label: 'Bot check', help: 'Site shows a bot check; open it yourself' },
  { key: 'parked', label: 'Domain parked', help: 'Website is parked or for sale; company may have closed' },
  { key: 'site-down', label: 'Site down', help: 'Website didn’t load' },
  { key: 'not-checked', label: 'Not checked', help: 'Not crawled yet (runs with Refresh, Re-find, or the browser crawl)' },
  { key: 'disabled', label: 'Disabled', help: 'Turned off (e.g. a duplicate entry)' },
];
const REASON_LABEL = Object.fromEntries(REASONS.map(r => [r.key, r.label])) as Record<Reason, string>;

function reasonText(c: Company): string {
  const r = reasonOf(c);
  if (r === 'unsupported') return `Uses ${c.board_status!.slice('unsupported:'.length)} (not supported)`;
  return REASON_LABEL[r];
}

export default function CompaniesTab({ version }: { version: number }) {
  const [companies, setCompanies] = useState<Company[] | null>(null);
  const [q, setQ] = useState('');
  const [filter, setFilter] = useStored<Filter>('c.filter', 'all');
  const [reason, setReason] = useStored<Reason | ''>('c.reason', '');
  const [shown, setShown] = useState(PAGE);
  const [editing, setEditing] = useState<Company | null>(null);
  const [adding, setAdding] = useState(false);
  const act = useAction();

  const load = useCallback(async () => {
    const list = await act(() => api.companies());
    if (list) setCompanies(list);
  }, [act]);
  useEffect(() => { load(); }, [load, version]);
  useEffect(() => setShown(PAGE), [q, filter, reason]);

  const reasonCounts = useMemo(() => {
    const m = new Map<Reason, number>();
    for (const c of companies ?? []) m.set(reasonOf(c), (m.get(reasonOf(c)) ?? 0) + 1);
    return m;
  }, [companies]);

  const list = useMemo(() => (companies ?? []).filter(c => {
    if (filter === 'board' && !hasBoard(c)) return false;
    if (filter === 'none' && c.ats !== 'none') return false;
    if (filter === 'unchecked' && c.ats) return false;
    if (filter === 'nosite' && c.domain) return false;
    if (filter === 'error' && !c.last_error) return false;
    if (filter === 'jobs' && !c.active_jobs) return false;
    if (filter === 'cawide' && !c.canada_wide) return false;
    if (filter === 'nolayoffs' && !c.no_layoffs) return false;
    if (filter === 'disabled' && c.enabled) return false;
    if (reason && reasonOf(c) !== reason) return false;
    const s = q.trim().toLowerCase();
    return !s || `${c.name} ${c.domain ?? ''} ${c.ats ?? ''}`.toLowerCase().includes(s);
  }), [companies, q, filter, reason]);

  const queue = async (c: Company, what: 'scrape' | 'discover') => {
    const ok = await act(() => (what === 'scrape' ? api.scrapeCompany(c.id) : api.discoverCompany(c.id)),
      what === 'scrape' ? `Pulling jobs from ${c.name}…` : `Looking for ${c.name}'s job board…`);
    if (ok !== undefined) pollNow();
  };

  const toggleCanadaWide = async (c: Company) => {
    const on = !c.canada_wide;
    const ok = await act(() => api.updateCompany(c.id, { canadaWide: on }));
    if (ok === undefined) return;
    setCompanies(cs => cs?.map(x => x.id === c.id ? { ...x, canada_wide: on ? 1 : 0 } : x) ?? cs);
    if (on && hasBoard(c)) await queue(c, 'scrape');
  };

  const actions = (c: Company) => (
    <>
      <button className="btn small" disabled={!hasBoard(c)} onClick={() => queue(c, 'scrape')}>Pull</button>
      <button className="btn small" onClick={() => queue(c, 'discover')}>Re-find</button>
      <button className={`btn small ${c.canada_wide ? 'on' : ''}`} aria-pressed={!!c.canada_wide}
        title="Keep this company's jobs anywhere in Canada, not just Vancouver / BC / remote" onClick={() => toggleCanadaWide(c)}>
        {c.canada_wide ? '✓ ' : ''}CA-wide
      </button>
      <button className="btn small" onClick={() => setEditing(c)}>Edit</button>
    </>
  );

  return (
    <section>
      <div className="filters">
        <input type="search" value={q} onChange={e => setQ(e.target.value)} placeholder="Search companies…" aria-label="Search companies" />
        <select value={filter} onChange={e => setFilter(e.target.value as Filter)} aria-label="Company filter">
          <option value="all">All companies</option>
          <option value="board">Job board found</option>
          <option value="none">No board found</option>
          <option value="nosite">No website on file</option>
          <option value="unchecked">Not checked yet</option>
          <option value="error">Errors</option>
          <option value="jobs">Has matching jobs</option>
          <option value="cawide">Canada-wide (big employers)</option>
          <option value="nolayoffs">✓ No layoffs</option>
          <option value="disabled">Disabled</option>
        </select>
        <span className="count">{companies ? `${list.length} of ${companies.length}` : ''}</span>
        <button className="btn" onClick={() => setAdding(true)}>+ Add company</button>
      </div>
      {companies && (
        <div className="chips reasons" role="group" aria-label="Why each company has or lacks a job board">
          {REASONS.filter(r => reasonCounts.get(r.key)).map(r => (
            <button key={r.key} className={reason === r.key ? 'on' : ''} title={r.help} aria-pressed={reason === r.key}
              onClick={() => setReason(reason === r.key ? '' : r.key)}>
              {r.label} <b>{reasonCounts.get(r.key)}</b>
            </button>
          ))}
        </div>
      )}

      <div className="table-wrap">
        <table className="companies">
          <thead>
            <tr><th>Company</th><th className="hide-sm">Job board</th><th className="hide-sm">Found via</th><th className="hide-sm">Matches</th><th className="hide-sm">Last pulled</th><th className="hide-sm" /></tr>
          </thead>
          <tbody>
            {list.slice(0, shown).map(c => {
              const url = boardUrl(c.ats, c.ats_slug, c.careers_url ?? (c.domain ? `https://${c.domain}` : null));
              return (
                <tr key={c.id} className={c.enabled ? '' : 'closed'} onClick={() => setEditing(c)}>
                  <td>
                    <div className="title">{c.name} {!!c.no_layoffs && <NoLayoffsTag />} {!!c.canada_wide && <span className="tag" title="Jobs anywhere in Canada are kept">CA-wide</span>}</div>
                    <div className="sub">{c.domain ?? <i>no website on file</i>}{c.category ? ` · ${c.category}` : ''}</div>
                    <div className="show-sm-block stack" onClick={e => e.stopPropagation()}>
                      <div><BoardCell c={c} url={url} /> · <Matches c={c} /> matching</div>
                      <div className="actions">{actions(c)}</div>
                    </div>
                  </td>
                  <td className="hide-sm" onClick={e => e.stopPropagation()}><BoardCell c={c} url={url} /></td>
                  <td className="hide-sm sub">{c.discovery}</td>
                  <td className="hide-sm"><Matches c={c} /></td>
                  <td className="hide-sm sub">{c.scraped_at ? `${ago(c.scraped_at)} ago` : ''}</td>
                  <td className="actions hide-sm" onClick={e => e.stopPropagation()}>{actions(c)}</td>
                </tr>
              );
            })}
          </tbody>
        </table>
        {!companies && <div className="empty">Loading…</div>}
        {companies && list.length === 0 && <div className="empty">No companies match.</div>}
        {list.length > shown && (
          <div className="more">
            <span className="sub">Showing {shown} of {list.length}</span>
            <button className="btn" onClick={() => setShown(s => s + PAGE)}>Show more</button>
            <button className="btn" onClick={() => setShown(list.length)}>Show all</button>
          </div>
        )}
      </div>

      {editing && <CompanyEditor company={editing} onClose={() => setEditing(null)} onSaved={() => { setEditing(null); load(); }} />}
      {adding && <AddCompany onClose={() => setAdding(false)} onAdded={() => { setAdding(false); load(); pollNow(); }} />}
    </section>
  );
}

function BoardCell({ c, url }: { c: Company; url: string | null }) {
  return (
    <>
      {hasBoard(c)
        ? <><a href={url ?? undefined} target="_blank" rel="noopener noreferrer">{ATS_LABEL[c.ats!] ?? c.ats}</a> <span className="sub clip">{c.ats_slug}</span></>
        : c.ats === 'none'
          ? <><span className="sub" title={REASONS.find(r => r.key === reasonOf(c))?.help}>{reasonText(c)}</span>{url && <> · <a href={url} target="_blank" rel="noopener noreferrer">{c.careers_url ? 'careers ↗' : 'site ↗'}</a></>}</>
          : <span className="sub">not checked yet</span>}
      {c.last_error && <div><span className="tag err" title={c.last_error}>{c.last_error.slice(0, 60)}</span></div>}
    </>
  );
}

function Matches({ c }: { c: Company }) {
  return <>{c.active_jobs ? <b>{c.active_jobs}</b> : <span className="sub">0</span>} <span className="sub">/ {c.jobs_total ?? 0}</span></>;
}

function AtsSelect({ value, onChange, allowAuto }: { value: string; onChange: (v: string) => void; allowAuto?: boolean }) {
  return (
    <select value={value} onChange={e => onChange(e.target.value)}>
      {allowAuto ? <option value="">Auto-detect</option> : <option value="none">None / not found</option>}
      {Object.entries(ATS_LABEL).map(([k, v]) => <option key={k} value={k}>{v}</option>)}
    </select>
  );
}

function CompanyEditor({ company, onClose, onSaved }: { company: Company; onClose: () => void; onSaved: () => void }) {
  const [domain, setDomain] = useState(company.domain ?? '');
  const [ats, setAts] = useState(company.ats && company.ats !== '' ? company.ats : 'none');
  const [slug, setSlug] = useState(company.ats_slug ?? '');
  const [enabled, setEnabled] = useState(!!company.enabled);
  const [canadaWide, setCanadaWide] = useState(!!company.canada_wide);
  const [finding, setFinding] = useState(false);
  const [found, setFound] = useState<string | null>(null);
  const act = useAction();

  const findWebsite = async () => {
    setFinding(true);
    setFound(null);
    const r = await act(() => api.findWebsite(company.id));
    setFinding(false);
    if (!r) return;
    if (r.domain) { setDomain(r.domain); setFound(`Found ${r.domain}: ${r.why}. Save to keep it.`); }
    else setFound('No website found. Paste it in if you know it.');
  };

  const submit = async (e: FormEvent) => {
    e.preventDefault();
    const boardChanged = ats !== (company.ats ?? 'none') || slug !== (company.ats_slug ?? '');
    const ok = await act(() => api.updateCompany(company.id, {
      domain: domain.trim(), ats, slug: ats === 'none' ? '' : slug.trim(), enabled, canadaWide,
    }), 'Saved');
    if (ok === undefined) return;
    if (enabled && ats !== 'none' && (boardChanged || canadaWide !== !!company.canada_wide)) {
      await act(() => api.scrapeCompany(company.id));
      pollNow();
    }
    onSaved();
  };

  return (
    <Modal title={company.name} onClose={onClose}>
      <form onSubmit={submit} className="form">
        <label>Website
          <span className="input-row">
            <input value={domain} onChange={e => setDomain(e.target.value)} placeholder="example.com" />
            <button type="button" className="btn" disabled={finding} onClick={findWebsite}>{finding ? 'Searching…' : 'Find website'}</button>
          </span>
          {found && <span className="hint">{found}</span>}
        </label>
        <label>Job board <AtsSelect value={ats} onChange={setAts} /></label>
        {ats !== 'none' && (
          <label>Board slug <input value={slug} onChange={e => setSlug(e.target.value)} required />
            {SLUG_HINT[ats] && <span className="hint">{SLUG_HINT[ats]}</span>}</label>
        )}
        <label className="toggle"><input type="checkbox" checked={canadaWide} onChange={e => setCanadaWide(e.target.checked)} />
          Keep jobs anywhere in Canada (big employer)</label>
        <label className="toggle"><input type="checkbox" checked={enabled} onChange={e => setEnabled(e.target.checked)} />
          Enabled {!enabled && <span className="hint">(its untracked jobs are hidden)</span>}</label>
        {company.last_error && <p className="hint">Last error: {company.last_error}</p>}
        <div className="form-actions">
          <button type="button" className="btn" onClick={onClose}>Cancel</button>
          <button className="btn primary">Save</button>
        </div>
      </form>
    </Modal>
  );
}

function AddCompany({ onClose, onAdded }: { onClose: () => void; onAdded: () => void }) {
  const [name, setName] = useState('');
  const [domain, setDomain] = useState('');
  const [ats, setAts] = useState('');
  const [slug, setSlug] = useState('');
  const act = useAction();

  const submit = async (e: FormEvent) => {
    e.preventDefault();
    const ok = await act(() => api.addCompany({ name: name.trim(), domain: domain.trim(), ats: ats || undefined, slug: slug.trim() || undefined }),
      `Added ${name.trim()}. Finding its jobs…`);
    if (ok !== undefined) onAdded();
  };

  return (
    <Modal title="Add a company" onClose={onClose}>
      <form onSubmit={submit} className="form">
        <p className="hint">A name and website is enough: the app finds the job board and pulls jobs right away.</p>
        <label>Company name <input value={name} onChange={e => setName(e.target.value)} required autoFocus /></label>
        <label>Website <input value={domain} onChange={e => setDomain(e.target.value)} placeholder="example.com" /></label>
        <label>Job board <AtsSelect value={ats} onChange={setAts} allowAuto /></label>
        {ats && (
          <label>Board slug <input value={slug} onChange={e => setSlug(e.target.value)} required />
            {SLUG_HINT[ats] && <span className="hint">{SLUG_HINT[ats]}</span>}</label>
        )}
        <div className="form-actions">
          <button type="button" className="btn" onClick={onClose}>Cancel</button>
          <button className="btn primary">Add</button>
        </div>
      </form>
    </Modal>
  );
}
