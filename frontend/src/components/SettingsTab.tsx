import { useEffect, useState } from 'react';
import { api, type RunKind } from '../api';
import type { Level, Profile, ProfileResponse } from '../types';
import { LEVEL_LABEL } from '../util';
import { useAction } from './Toast';
import { pollNow } from '../App';

const TARGETABLE: Level[] = ['intern', 'new_grad', 'junior', 'intermediate', 'senior', 'staff'];

export default function SettingsTab() {
  const [data, setData] = useState<ProfileResponse | null>(null);
  const [form, setForm] = useState<Profile | null>(null);
  const [exclude, setExclude] = useState('');
  const [newSkill, setNewSkill] = useState('');
  const act = useAction();

  const apply = (r: ProfileResponse) => {
    setData(r);
    setForm(r.profile);
    setExclude(r.profile.excludeTitleKeywords.join(', '));
  };
  useEffect(() => { act(() => api.profile()).then(r => r && apply(r)); }, [act]);

  if (!data || !form) return <p className="hint">Loading…</p>;
  const detected = new Set(data.detectedSkills);

  /** Skill edits save immediately (each triggers a background re-score). */
  const saveSkills = async (mutate: (p: Profile) => void) => {
    const p = structuredClone(data.profile);
    mutate(p);
    const r = await act(() => api.saveProfile(p));
    if (r) {
      // Keep any unsaved edits in the Profile card; only the skills part was saved.
      setForm({ ...r.profile, ...pickUnsaved(form, data.profile) });
      setData(r);
      pollNow();
    }
  };

  const addSkill = () => {
    const s = newSkill.trim();
    if (!s) return;
    saveSkills(p => {
      p.ignoredSkills = p.ignoredSkills.filter(x => x !== s);
      if (!p.extraSkills.includes(s)) p.extraSkills.push(s);
    });
    setNewSkill('');
  };

  const saveProfile = async () => {
    const p: Profile = {
      ...data.profile,
      yearsExperience: Number.isFinite(form.yearsExperience) ? form.yearsExperience : 0,
      targetLevels: form.targetLevels,
      needsSponsorship: form.needsSponsorship,
      excludeTitleKeywords: exclude.split(',').map(s => s.trim()).filter(Boolean),
      applyThreshold: form.applyThreshold || 68,
      maybeThreshold: form.maybeThreshold || 50,
    };
    if (p.maybeThreshold > p.applyThreshold) { act(() => Promise.reject(new Error('"Maybe" threshold must be at or below "Apply".'))); return; }
    const r = await act(() => api.saveProfile(p), 'Saved. Re-scoring all jobs in the background…');
    if (r) { apply(r); pollNow(); }
  };

  const run = async (kind: RunKind, force = false) => {
    const ok = await act(() => api.run(kind, force), 'Started');
    if (ok !== undefined) pollNow();
  };

  return (
    <section className="grid2">
      <div className="card">
        <h3>Resume</h3>
        <p className="hint">{data.resumeChars ? `Resume loaded (${data.resumeChars.toLocaleString()} characters of text). Upload a new PDF to replace it.` : 'No resume found. Upload your resume PDF.'}</p>
        <input type="file" accept="application/pdf" onChange={async e => {
          const f = e.target.files?.[0];
          if (!f) return;
          const r = await act(() => api.uploadResume(f), 'Resume uploaded. Re-scoring…');
          if (r) { apply(r); pollNow(); }
          e.target.value = '';
        }} />
        <h4>Skills used for scoring</h4>
        <p className="hint">Click a skill to stop counting it. Found in your resume unless marked “added”.</p>
        <div className="skillchips">
          {data.skills.map(s => (
            <button key={s} title="Click to stop counting" onClick={() => saveSkills(p => {
              if (p.extraSkills.includes(s)) p.extraSkills = p.extraSkills.filter(x => x !== s);
              else if (!p.ignoredSkills.includes(s)) p.ignoredSkills.push(s);
            })}>{s}{!detected.has(s) && <em> added</em>}</button>
          ))}
        </div>
        <div className="formrow">
          <input list="all-skills" value={newSkill} onChange={e => setNewSkill(e.target.value)} placeholder="Add a skill you have…"
            onKeyDown={e => { if (e.key === 'Enter') addSkill(); }} />
          <datalist id="all-skills">{data.allSkills.map(s => <option key={s} value={s} />)}</datalist>
          <button className="btn" onClick={addSkill}>Add</button>
        </div>
        {data.profile.ignoredSkills.length > 0 && (
          <>
            <h4>Not counted</h4>
            <div className="skillchips">
              {data.profile.ignoredSkills.map(s => (
                <button key={s} title="Click to count again" onClick={() => saveSkills(p => { p.ignoredSkills = p.ignoredSkills.filter(x => x !== s); })}>{s}</button>
              ))}
            </div>
          </>
        )}
      </div>

      <div className="card">
        <h3>Profile</h3>
        <label>Years of experience
          <input type="number" step="0.25" min="0" value={form.yearsExperience}
            onChange={e => setForm({ ...form, yearsExperience: e.target.valueAsNumber })} />
        </label>
        <p className="hint">Count co-ops, internships and contract work. Set it to whatever you'd honestly claim on an application.</p>
        <span className="lbl">Target levels</span>
        <div className="checks">
          {TARGETABLE.map(l => (
            <label key={l}><input type="checkbox" checked={form.targetLevels.includes(l)}
              onChange={e => setForm({ ...form, targetLevels: e.target.checked ? [...form.targetLevels, l] : form.targetLevels.filter(x => x !== l) })} /> {LEVEL_LABEL[l]}</label>
          ))}
        </div>
        <label className="toggle"><input type="checkbox" checked={form.needsSponsorship} onChange={e => setForm({ ...form, needsSponsorship: e.target.checked })} /> I need visa sponsorship</label>
        <label>Hide titles containing (comma separated)
          <input value={exclude} onChange={e => setExclude(e.target.value)} placeholder="e.g. Salesforce, SAP, Embedded" />
        </label>
        <div className="formrow">
          <label>“Apply” at score ≥ <input type="number" min="0" max="100" value={form.applyThreshold} onChange={e => setForm({ ...form, applyThreshold: e.target.valueAsNumber })} /></label>
          <label>“Maybe” at ≥ <input type="number" min="0" max="100" value={form.maybeThreshold} onChange={e => setForm({ ...form, maybeThreshold: e.target.valueAsNumber })} /></label>
        </div>
        <button className="btn primary" onClick={saveProfile}>Save &amp; re-score</button>
      </div>

      <div className="card">
        <h3>Data</h3>
        <p className="hint">Jobs refresh automatically every 6 hours while the app is running. Companies with no board found are re-checked every 14 days, including in a headless browser for careers pages that need JavaScript.</p>
        <div className="formrow">
          <button className="btn primary" onClick={() => run('refresh')}>Refresh everything now</button>
          <button className="btn" onClick={() => run('scrape')}>Pull jobs only</button>
          <button className="btn" onClick={() => run('discover', true)}>Re-find all job boards</button>
          <button className="btn" onClick={() => run('rescore')}>Re-score all</button>
          <button className="btn" onClick={() => run('websites', true)} title="For companies with no website on file: find it, then look for its job board">Find missing websites</button>
          <button className="btn" onClick={() => run('crawl')} title="Open every company with a website but no job board in a headless browser: homepage → careers → open positions">Crawl careers pages (browser)</button>
        </div>
      </div>

      <div className="card">
        <h3>How the score works</h3>
        <ul className="explain">
          <li><b>Skills (40)</b>: required skills in the posting that you have. Preferred / nice-to-have ones count less, and close substitutes (Vue when you know React, MySQL vs PostgreSQL) get half credit.</li>
          <li><b>Experience (20)</b>: the smallest “N+ years” the posting asks for vs. your years.</li>
          <li><b>Level (20)</b>: new grad / junior score highest. Senior roles are capped at 45 and staff+ at 30.</li>
          <li><b>Similarity (15)</b>: how close the whole posting is to your resume, using a small sentence-embedding model (all-MiniLM-L6-v2) that runs inside the Java app on your CPU.</li>
          <li><b>Location (5)</b>: Metro Vancouver &gt; remote Canada &gt; elsewhere in BC &gt; elsewhere in Canada (big employers only).</li>
          <li><b>Penalties</b>: Master's/PhD required (−10), French/bilingual (−8), Bachelor's with no “or equivalent” (−4). Clearance and citizenship requirements are flagged.</li>
        </ul>
      </div>
    </section>
  );
}

/** Keeps unsaved Profile-card edits when a skill click saves the profile underneath them. */
function pickUnsaved(form: Profile, before: Profile): Partial<Profile> {
  const out: Partial<Profile> = {};
  (['yearsExperience', 'targetLevels', 'needsSponsorship', 'applyThreshold', 'maybeThreshold'] as const).forEach(k => {
    if (JSON.stringify(form[k]) !== JSON.stringify(before[k])) (out as Record<string, unknown>)[k] = form[k];
  });
  return out;
}
