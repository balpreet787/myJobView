import { useState } from 'react';
import type { JobPatch } from '../api';
import type { Job, Status } from '../types';
import { ago, fmtDate, STATUS_LABEL, today } from '../util';
import { Score, StatusSelect } from './Common';

const COLS: Status[] = ['saved', 'applied', 'interview', 'offer', 'rejected'];

export default function TrackerTab({ jobs, onOpen, onPatch }: {
  jobs: Job[];
  onOpen: (id: number) => void;
  onPatch: (id: number, p: JobPatch) => Promise<unknown>;
}) {
  const [dragOver, setDragOver] = useState<Status | null>(null);
  const t = today();
  const tracked = jobs.filter(j => COLS.includes(j.status));

  return (
    <section>
      <p className="hint">Drag cards between columns, or change the status on a card. Follow-ups that are due are outlined.
        {tracked.length === 0 && ' Nothing tracked yet: set a job to Saved or Applied on the Jobs tab.'}</p>
      <div className="board">
        {COLS.map(col => {
          const items = jobs.filter(j => j.status === col).sort((a, b) => (b.status_at ?? '').localeCompare(a.status_at ?? ''));
          return (
            <div key={col} className={`col ${dragOver === col ? 'drag' : ''}`}
              onDragOver={e => { e.preventDefault(); setDragOver(col); }}
              onDragLeave={e => { if (!e.currentTarget.contains(e.relatedTarget as Node)) setDragOver(null); }}
              onDrop={e => {
                e.preventDefault();
                setDragOver(null);
                const id = Number(e.dataTransfer.getData('text/plain'));
                const job = jobs.find(j => j.id === id);
                if (job && job.status !== col) onPatch(id, { status: col });
              }}>
              <h3><span>{STATUS_LABEL[col]}</span><span>{items.length}</span></h3>
              {items.map(j => {
                const due = !!j.follow_up && j.follow_up <= t && col !== 'rejected' && col !== 'offer';
                return (
                  <div key={j.id} className={`kcard ${due ? 'overdue' : ''}`} draggable
                    onDragStart={e => { e.dataTransfer.setData('text/plain', String(j.id)); e.dataTransfer.effectAllowed = 'move'; }}
                    onClick={() => onOpen(j.id)}>
                    <div className="title">{j.title}</div>
                    <div className="sub">{j.company}</div>
                    <div className="meta">
                      <Score score={j.score} verdict={j.verdict} />
                      <span className={`sub ${due ? 'due' : ''}`}>
                        {j.follow_up ? `follow up ${fmtDate(j.follow_up)}` : j.status_at ? `${ago(j.status_at)} ago` : ''}
                      </span>
                    </div>
                    <div className="card-status" onClick={e => e.stopPropagation()}>
                      <StatusSelect value={j.status} onChange={s => onPatch(j.id, { status: s })} />
                    </div>
                  </div>
                );
              })}
            </div>
          );
        })}
      </div>
    </section>
  );
}
