import { useEffect, useState } from 'react';
import type { Level, LocType, Status } from './types';

export const LEVEL_LABEL: Record<Level, string> = {
  new_grad: 'New grad', junior: 'Junior', intermediate: 'Intermediate', unspecified: 'Unspecified',
  intern: 'Intern', senior: 'Senior', staff: 'Staff+',
};
export const LOC_LABEL: Record<LocType, string> = {
  vancouver: 'Metro Van', 'remote-canada': 'Remote CA', bc: 'Other BC', canada: 'Elsewhere CA',
};
export const STATUSES: Status[] = ['new', 'saved', 'applied', 'interview', 'offer', 'rejected', 'hidden'];
export const STATUS_LABEL: Record<Status, string> = {
  new: 'Not tracked', saved: 'Saved', applied: 'Applied', interview: 'Interview', offer: 'Offer', rejected: 'Rejected', hidden: 'Hidden',
};

export const ATS_LABEL: Record<string, string> = {
  greenhouse: 'Greenhouse', lever: 'Lever', ashby: 'Ashby', smartrecruiters: 'SmartRecruiters', workable: 'Workable',
  recruitee: 'Recruitee', bamboohr: 'BambooHR', workday: 'Workday', amazon: 'amazon.jobs', eightfold: 'Eightfold',
  apple: 'Apple Jobs', oracle: 'Oracle Cloud', successfactors: 'SuccessFactors', jobvite: 'Jobvite', rippling: 'Rippling',
  pinpoint: 'Pinpoint', atlassian: 'Atlassian', avature: 'Avature', google: 'Google Careers',
  jazzhr: 'JazzHR', breezy: 'Breezy HR', teamtailor: 'Teamtailor', adp: 'ADP', dayforce: 'Dayforce', site: 'Careers page',
};

/** Slug format hints shown in the company editor. */
export const SLUG_HINT: Record<string, string> = {
  greenhouse: 'from job-boards.greenhouse.io/<slug>', lever: 'from jobs.lever.co/<slug>', ashby: 'from jobs.ashbyhq.com/<slug>',
  workday: 'tenant|wdN|Site, e.g. autodesk|wd1|Ext', eightfold: 'host|domain, e.g. apply.careers.microsoft.com|microsoft.com',
  oracle: 'host|siteNumber, e.g. edel.fa.us2.oraclecloud.com|CX_2001', avature: 'host|locale, e.g. careers.lululemon.com|en_US',
  successfactors: 'career site host, e.g. careers.telus.com', apple: 'Apple location id, e.g. canada-CANC', google: 'location, e.g. Canada',
  amazon: 'location text, e.g. Vancouver, British Columbia, Canada',
  jazzhr: 'from <slug>.applytojob.com', breezy: 'from <slug>.breezy.hr', teamtailor: 'from <slug>.teamtailor.com',
  site: 'full URL of the careers page that lists the jobs',
  adp: 'cid or cid|ccId from workforcenow.adp.com/...recruitment.html?cid=', dayforce: 'namespace from jobs.dayforcehcm.com/en-US/<namespace>/CANDIDATEPORTAL',
};

export function boardUrl(ats: string | null, slug: string | null, fallback: string | null): string | null {
  const s = slug ?? '';
  const [a, b, c] = s.split('|');
  switch (ats) {
    case 'greenhouse': return `https://job-boards.greenhouse.io/${s}`;
    case 'lever': return `https://jobs.lever.co/${s}`;
    case 'ashby': return `https://jobs.ashbyhq.com/${s}`;
    case 'smartrecruiters': return `https://jobs.smartrecruiters.com/${s}`;
    case 'workable': return `https://apply.workable.com/${s}`;
    case 'recruitee': return `https://${s}.recruitee.com`;
    case 'bamboohr': return `https://${s}.bamboohr.com/careers`;
    case 'workday': return `https://${a}.${b}.myworkdayjobs.com/${c}`;
    case 'amazon': return `https://www.amazon.jobs/en/search?loc_query=${encodeURIComponent(s)}`;
    case 'eightfold': return `https://${a}/careers`;
    case 'apple': return `https://jobs.apple.com/en-ca/search?location=${s}`;
    case 'oracle': return `https://${a}/hcmUI/CandidateExperience/en/sites/${b}`;
    case 'successfactors': return `https://${s}/search/`;
    case 'jobvite': return `https://jobs.jobvite.com/${s}/jobs`;
    case 'rippling': return `https://ats.rippling.com/${s}/jobs`;
    case 'pinpoint': return `https://${s}.pinpointhq.com`;
    case 'google': return `https://www.google.com/about/careers/applications/jobs/results/?location=${encodeURIComponent(s)}`;
    case 'atlassian': return 'https://www.atlassian.com/company/careers/all-jobs';
    case 'avature': return `https://${a}/${b}/careers/SearchJobs`;
    case 'jazzhr': return `https://${s}.applytojob.com/apply`;
    case 'breezy': return `https://${s}.breezy.hr`;
    case 'teamtailor': return `https://${s}.teamtailor.com/jobs`;
    case 'adp': return `https://workforcenow.adp.com/mascsr/default/mdf/recruitment/recruitment.html?cid=${a}${b ? `&ccId=${b}` : ''}&lang=en_CA`;
    case 'dayforce': return `https://jobs.dayforcehcm.com/en-US/${a}/${b || 'CANDIDATEPORTAL'}`;
    case 'site': return s || fallback;
    default: return fallback;
  }
}

/** Parses ISO instants and ISO dates. Date-only values ("2026-11-25") are read as local dates, not UTC midnight. */
export function parseDate(iso: string | null | undefined): Date | null {
  if (!iso) return null;
  const m = /^(\d{4})-(\d{2})-(\d{2})$/.exec(iso);
  const d = m ? new Date(+m[1], +m[2] - 1, +m[3]) : new Date(iso);
  return Number.isNaN(d.getTime()) ? null : d;
}

/** "5m", "3h", "12d". Returns '' for anything unparseable. */
export function ago(iso: string | null | undefined): string {
  const t = parseDate(iso)?.getTime();
  if (t == null) return '';
  const d = Math.max(0, (Date.now() - t) / 1000);
  if (d < 3600) return Math.max(1, Math.round(d / 60)) + 'm';
  if (d < 86400) return Math.round(d / 3600) + 'h';
  return Math.round(d / 86400) + 'd';
}

export function toTime(iso: string | null | undefined): number {
  return parseDate(iso)?.getTime() ?? 0;
}

/** "Nov 20" (or "Nov 20, 2025" when not this year). */
export function fmtDate(iso: string | null | undefined): string {
  const d = parseDate(iso);
  if (!d) return '';
  const sameYear = d.getFullYear() === new Date().getFullYear();
  return d.toLocaleDateString('en-CA', { month: 'short', day: 'numeric', ...(sameYear ? {} : { year: 'numeric' }) });
}

/** Posting date when the job system gives one, otherwise when we first saw it. */
export function postedInfo(j: { posted_at: string | null; first_seen: string }): { date: string; ago: string; known: boolean; sort: number } {
  const known = !!parseDate(j.posted_at);
  const src = known ? j.posted_at : j.first_seen;
  return { date: fmtDate(src), ago: ago(src), known, sort: toTime(src) };
}

/** A posting is fresh when posted in the last 30 days, or when the job board gives no date. A job the app only just
 *  found (say, from a company added today) isn't "new" if it was posted years ago. */
export function freshPosting(j: { posted_at: string | null; first_seen: string }): boolean {
  const p = postedInfo(j);
  return !p.known || Date.now() - p.sort < 30 * 864e5;
}

export const today = () => new Date().toLocaleDateString('en-CA'); // YYYY-MM-DD in local time

// ---------- localStorage-backed state ----------
const PREFIX = 'mjv2.';
function read<T>(key: string, fallback: T): T {
  try {
    const v = localStorage.getItem(PREFIX + key);
    return v == null ? fallback : (JSON.parse(v) as T);
  } catch {
    return fallback;
  }
}
function write(key: string, value: unknown) {
  try { localStorage.setItem(PREFIX + key, JSON.stringify(value)); } catch { /* private mode / quota */ }
}

/** useState that survives reloads. */
export function useStored<T>(key: string, fallback: T): [T, (v: T | ((prev: T) => T)) => void] {
  const [value, setValue] = useState<T>(() => read(key, fallback));
  useEffect(() => write(key, value), [key, value]);
  return [value, setValue];
}

/**
 * "New since last visit" baseline. A visit ends after 2 hours of inactivity, so reloading the page
 * (or coming back after lunch) doesn't wipe the NEW badges, but tomorrow's session shows only tomorrow's jobs.
 */
export function visitBaseline(): string | null {
  const SESSION_GAP = 2 * 3600 * 1000;
  const v = read<{ baseline: string | null; lastActive: string | null }>('visit', { baseline: null, lastActive: null });
  const now = new Date();
  let baseline = v.baseline;
  if (!v.lastActive || now.getTime() - new Date(v.lastActive).getTime() > SESSION_GAP) baseline = v.lastActive;
  write('visit', { baseline, lastActive: now.toISOString() });
  return baseline;
}
export function touchVisit() {
  const v = read<{ baseline: string | null; lastActive: string | null }>('visit', { baseline: null, lastActive: null });
  write('visit', { ...v, lastActive: new Date().toISOString() });
}

/** True when a key press is meant for a text field or menu, so single-letter shortcuts should leave it alone. */
export function typingIn(e: KeyboardEvent): boolean {
  if (e.metaKey || e.ctrlKey || e.altKey) return true;
  const t = e.target as HTMLElement | null;
  return !!t && (t.isContentEditable || ['INPUT', 'TEXTAREA', 'SELECT'].includes(t.tagName));
}

const DAY_MS = 864e5;
/** Days since the job was posted (or first found when the board gives no date). */
export function ageDays(j: { posted_at: string | null; first_seen: string }): number {
  return (Date.now() - postedInfo(j).sort) / DAY_MS;
}

/** Lowest annual pay a posting states, in dollars (hourly × 2080, monthly × 12); 0 when none. */
export function salaryMin(j: { salary?: string | null }): number {
  const m = /\$([\d.]+)(k)?/.exec(j.salary ?? '');
  if (!m) return 0;
  const v = parseFloat(m[1]) * (m[2] ? 1000 : 1);
  if (/\/hr/.test(j.salary ?? '')) return v * 2080;
  if (/\/mo/.test(j.salary ?? '')) return v * 12;
  return v;
}

/** How far a job's score can be trusted; older scores without it fall back to the recognized-skill count. */
export function confidenceOf(j: { summary?: { confidence?: string | null; evidence?: number | null } }): 'high' | 'medium' | 'low' {
  const c = j.summary?.confidence;
  if (c === 'high' || c === 'medium' || c === 'low') return c;
  const e = j.summary?.evidence ?? 0;
  return e >= 4 ? 'high' : e >= 2 ? 'medium' : 'low';
}

export const followUpIn = (days: number) => new Date(Date.now() + days * DAY_MS).toLocaleDateString('en-CA');
