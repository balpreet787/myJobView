// Shapes returned by the Java API (com.myjobview.web.ApiController). SQLite booleans arrive as 0/1.

export type Verdict = 'apply' | 'maybe' | 'skip';
export type Level = 'new_grad' | 'junior' | 'intermediate' | 'unspecified' | 'intern' | 'senior' | 'staff';
export type LocType = 'vancouver' | 'remote-canada' | 'bc' | 'canada';
export type Status = 'new' | 'saved' | 'applied' | 'interview' | 'offer' | 'rejected' | 'hidden';

export interface JobSummary {
  reasons?: string[] | null;
  flags?: string[] | null;
  missingRequired?: string[] | null;
  skills?: string[] | null;
  /** How many required skills the posting lists that we recognized; a score built on 1-2 is weak. */
  evidence?: number | null;
  matchedRequired?: string[] | null;
  partialRequired?: string[] | null;
  matchedPreferred?: string[] | null;
  /** 0-1: share of the posting's skills that are on the resume. */
  skillScore?: number | null;
  /** How far the score can be trusted, from how many skills were recognized in the posting. */
  confidence?: 'high' | 'medium' | 'low' | null;
}

export interface Job {
  id: number;
  title: string;
  location: string | null;
  location_type: LocType | null;
  url: string;
  posted_at: string | null;
  first_seen: string;
  last_seen: string;
  active: number;
  level: Level | null;
  min_years: number | null;
  score: number | null;
  verdict: Verdict | null;
  status: Status;
  starred: number;
  notes: string | null;
  follow_up: string | null;
  status_at: string | null;
  /** Pay range stated in the posting, e.g. "$120k–$160k" or "$40–$50/hr" (" USD" when in US dollars). */
  salary?: string | null;
  /** You've saved a resume or cover letter for this job. */
  has_docs?: number | boolean | null;
  company_id: number;
  company: string;
  company_category: string | null;
  company_no_layoffs?: number;
  ats: string;
  summary?: JobSummary;
}

export interface Breakdown {
  skills?: {
    score: number;
    matchedRequired?: string[];
    partialRequired?: string[];
    missingRequired?: string[];
    matchedPreferred?: string[];
    missingPreferred?: string[];
  };
  experience?: { score: number; required?: number | null; yours?: number };
  level?: { score: number; level?: string };
  similarity?: { score: number; raw: number; method: string };
  location?: { score: number; type: string };
  penalty?: number;
  flags?: string[];
  reasons?: string[];
  weights?: { skills: number; experience: number; level: number; similarity: number; location: number };
}

export interface JobDetail extends Omit<Job, 'summary' | 'company_id' | 'ats'> {
  company_id: number;
  description: string | null;
  breakdown: Breakdown | null;
  company_domain: string | null;
}

export interface Company {
  id: number;
  name: string;
  domain: string | null;
  category: string | null;
  source: string | null;
  ats: string | null;
  ats_slug: string | null;
  discovery: string | null;
  careers_url: string | null;
  enabled: number;
  discovered_at: string | null;
  scraped_at: string | null;
  last_error: string | null;
  jobs_total: number | null;
  jobs_matched: number | null;
  canada_wide: number | null;
  no_layoffs: number;
  board_status: string | null;
  active_jobs: number;
}

export interface RunLog { kind: string; started_at: string; ended_at: string; summary: string }

export interface AppStatus {
  task: string | null;
  done: number;
  total: number;
  message: string | null;
  lastFinished: string | null;
  lastSummary: string | null;
  companies: number;
  companiesWithBoard: number;
  activeJobs: number;
  lastRuns: RunLog[];
}

export interface Profile {
  yearsExperience: number;
  targetLevels: string[];
  extraSkills: string[];
  ignoredSkills: string[];
  needsSponsorship: boolean;
  excludeTitleKeywords: string[];
  applyThreshold: number;
  maybeThreshold: number;
}

export interface ProfileResponse {
  profile: Profile;
  detectedSkills: string[];
  skills: string[];
  allSkills: string[];
  resumeChars: number;
}

export interface Stats {
  byLevel: { level: string; n: number }[];
  newPerDay: { day: string; n: number }[];
  appliedPerWeek: { week: string; n: number }[];
  topCompanies: { name: string; n: number; apply: number }[];
  topMissingSkills: { skill: string; n: number }[];
}

export type DocKind = 'resume' | 'cover' | 'info' | 'other';
export interface JobDocFile { name: string; kind: DocKind; size: number; modified: string }
export interface JobDocs { folder?: string; files: JobDocFile[] }
