import { useEffect, type ReactNode } from 'react';
import type { Status, Verdict } from '../types';
import { STATUSES, STATUS_LABEL } from '../util';

export function Score({ score, verdict, big }: { score: number | null; verdict: Verdict | null; big?: boolean }) {
  return <span className={`score ${verdict ?? 'skip'}${big ? ' big' : ''}`}>{score ?? '–'}</span>;
}

/** Toggle chips for a multi-select filter. */
export function Chips<T extends string>({ label, options, value, onChange }: {
  label: string;
  options: { v: T; label: string; title?: string }[];
  value: T[];
  onChange: (v: T[]) => void;
}) {
  return (
    <div className="chips" role="group" aria-label={label}>
      <span className="lbl">{label}</span>
      {options.map(o => {
        const on = value.includes(o.v);
        return (
          <button key={o.v} type="button" className={on ? 'on' : ''} aria-pressed={on} title={o.title}
            onClick={() => onChange(on ? value.filter(x => x !== o.v) : [...value, o.v])}>
            {o.label}
          </button>
        );
      })}
    </div>
  );
}

export function StatusSelect({ value, onChange }: { value: Status; onChange: (s: Status) => void }) {
  return (
    <select className="status" value={value} aria-label="Tracking status"
      onClick={e => e.stopPropagation()} onChange={e => onChange(e.target.value as Status)}>
      {STATUSES.map(s => <option key={s} value={s}>{STATUS_LABEL[s]}</option>)}
    </select>
  );
}

/** Side panel. Closes on Escape or a click on the dimmed backdrop. */
export function Drawer({ onClose, children }: { onClose: () => void; children: ReactNode }) {
  useEffect(() => {
    const onKey = (e: KeyboardEvent) => { if (e.key === 'Escape') onClose(); };
    document.addEventListener('keydown', onKey);
    document.body.classList.add('noscroll');
    return () => { document.removeEventListener('keydown', onKey); document.body.classList.remove('noscroll'); };
  }, [onClose]);
  return (
    <>
      <div className="scrim" onClick={onClose} />
      <aside className="drawer" role="dialog" aria-modal="true">
        <div className="drawer-head"><button className="icon" onClick={onClose} aria-label="Close">✕</button></div>
        <div className="drawer-body">{children}</div>
      </aside>
    </>
  );
}

/** Centered dialog for forms. */
export function Modal({ title, onClose, children }: { title: string; onClose: () => void; children: ReactNode }) {
  useEffect(() => {
    const onKey = (e: KeyboardEvent) => { if (e.key === 'Escape') onClose(); };
    document.addEventListener('keydown', onKey);
    return () => document.removeEventListener('keydown', onKey);
  }, [onClose]);
  return (
    <>
      <div className="scrim" onClick={onClose} />
      <div className="modal" role="dialog" aria-modal="true" aria-label={title}>
        <div className="modal-head"><h3>{title}</h3><button className="icon" onClick={onClose} aria-label="Close">✕</button></div>
        {children}
      </div>
    </>
  );
}

export function HBars<T>({ rows, label, value }: { rows: T[]; label: (r: T) => string; value: (r: T) => number }) {
  if (!rows.length) return <p className="hint">No data yet.</p>;
  const max = Math.max(1, ...rows.map(value));
  return (
    <div className="hbars">
      {rows.map((r, i) => (
        <div className="hbar" key={i}>
          <span className="t" title={label(r)}>{label(r)}</span>
          <span className="track"><span className="fill" style={{ width: `${(100 * value(r)) / max}%` }} /></span>
          <span className="v">{value(r)}</span>
        </div>
      ))}
    </div>
  );
}

export function VBars<T>({ rows, label, value }: { rows: T[]; label: (r: T) => string; value: (r: T) => number }) {
  if (!rows.length) return <p className="hint">No data yet.</p>;
  const max = Math.max(1, ...rows.map(value));
  return (
    <div className="bars">
      {rows.map((r, i) => (
        <div key={i} className="b" style={{ height: `${(100 * value(r)) / max}%` }} data-t={`${label(r)}: ${value(r)}`} title={`${label(r)}: ${value(r)}`} />
      ))}
    </div>
  );
}

/** Checkmark for companies on seed/no_layoffs.txt. */
export function NoLayoffsTag() {
  return <span className="tag ok" title="No confirmed layoffs of full-time staff (checked Dec 2026)">✓ No layoffs</span>;
}
