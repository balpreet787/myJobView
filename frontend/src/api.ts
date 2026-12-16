import type { AppStatus, Company, Job, JobDetail, JobDocs, Profile, ProfileResponse, Stats, Status } from './types';

export class ApiError extends Error {
  constructor(message: string, readonly status: number) {
    super(message);
  }
}

async function request<T>(path: string, opts: { method?: string; body?: unknown } = {}): Promise<T> {
  const isForm = opts.body instanceof FormData;
  const res = await fetch('/api' + path, {
    method: opts.method ?? 'GET',
    headers: opts.body !== undefined && !isForm ? { 'Content-Type': 'application/json' } : undefined,
    body: opts.body === undefined ? undefined : isForm ? (opts.body as FormData) : JSON.stringify(opts.body),
  });
  if (!res.ok) {
    let msg = res.status === 409 ? 'Another task is already running. Try again when it finishes.' : `${res.status} ${res.statusText}`;
    try {
      const j = await res.json();
      if (j?.error) msg = res.status === 409 && j.error === 'busy' ? msg : j.error;
    } catch { /* not JSON */ }
    throw new ApiError(msg, res.status);
  }
  const text = await res.text();
  return (text ? JSON.parse(text) : null) as T;
}

export type RunKind = 'refresh' | 'scrape' | 'rescore' | 'discover' | 'websites' | 'crawl';
export interface JobPatch { status?: Status; starred?: boolean; notes?: string; followUp?: string }
export interface CompanyPatch {
  name?: string; domain?: string; category?: string; ats?: string; slug?: string; enabled?: boolean; canadaWide?: boolean;
}

export const api = {
  status: () => request<AppStatus>('/status'),
  run: (kind: RunKind, force = false) =>
    request<unknown>(`/run/${kind}${force ? '?force=true' : ''}`, { method: 'POST' }),

  jobs: () => request<Job[]>('/jobs'),
  job: (id: number) => request<JobDetail>(`/jobs/${id}`),
  updateJob: (id: number, patch: JobPatch) => request<JobDetail>(`/jobs/${id}`, { method: 'PATCH', body: patch }),

  companies: () => request<Company[]>('/companies'),
  addCompany: (c: { name: string; domain?: string; ats?: string; slug?: string }) =>
    request<{ id: number }>('/companies', { method: 'POST', body: c }),
  updateCompany: (id: number, patch: CompanyPatch) => request<unknown>(`/companies/${id}`, { method: 'PUT', body: patch }),
  findWebsite: (id: number) => request<{ domain?: string; score?: number; why?: string }>(`/companies/${id}/website`),
  scrapeCompany: (id: number) => request<unknown>(`/companies/${id}/scrape`, { method: 'POST' }),
  discoverCompany: (id: number) => request<unknown>(`/companies/${id}/discover`, { method: 'POST' }),

  profile: () => request<ProfileResponse>('/profile'),
  saveProfile: (p: Profile) => request<ProfileResponse>('/profile', { method: 'PUT', body: p }),
  jobDocs: (id: number) => request<JobDocs>(`/jobs/${id}/docs`),
  uploadJobDoc: (id: number, kind: 'resume' | 'cover', file: File) => {
    const fd = new FormData();
    fd.append('file', file);
    return request<JobDocs>(`/jobs/${id}/docs/${kind}`, { method: 'POST', body: fd });
  },
  revealJobDocs: (id: number) => request<unknown>(`/jobs/${id}/docs/reveal`, { method: 'POST' }),
  jobDocUrl: (id: number, name: string) => `/api/jobs/${id}/docs/file?name=${encodeURIComponent(name)}`,
  uploadResume: (file: File) => {
    const fd = new FormData();
    fd.append('file', file);
    return request<ProfileResponse>('/resume', { method: 'POST', body: fd });
  },

  stats: () => request<Stats>('/stats'),
};
