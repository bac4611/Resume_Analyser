import React, { useEffect, useRef, useState } from 'react';
import { useNavigate } from 'react-router-dom';
import { Bell, X } from 'lucide-react';
import { useAuth } from '../context/AuthContext';
import { getCandidateNotificationsApi, markCandidateNotificationReadApi } from '../services/candidateService';
import './NotificationBell.css';

export default function NotificationBell() {
  const { token } = useAuth();
  const navigate = useNavigate();
  const root = useRef(null), trigger = useRef(null);
  const [open, setOpen] = useState(false);
  const [inbox, setInbox] = useState({ content: [], unreadCount: 0 });
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState('');
  const [revision, setRevision] = useState(0);
  const [busy, setBusy] = useState(false);

  useEffect(() => {
    if (!token) return undefined;
    const controller = new AbortController();
    let inFlight = false;
    const load = async () => {
      if (inFlight || document.visibilityState === 'hidden') return;
      inFlight = true;
      try {
        const result = await getCandidateNotificationsApi(controller.signal);
        if (!controller.signal.aborted) { setInbox(result); setError(''); }
      } catch (failure) {
        if (!controller.signal.aborted) setError(failure.message);
      } finally {
        inFlight = false;
        if (!controller.signal.aborted) setLoading(false);
      }
    };
    load();
    const timer = setInterval(load, 15000);
    window.addEventListener('focus', load);
    document.addEventListener('visibilitychange', load);
    return () => {
      controller.abort(); clearInterval(timer);
      window.removeEventListener('focus', load);
      document.removeEventListener('visibilitychange', load);
    };
  }, [token, revision]);

  useEffect(() => {
    if (!open) return undefined;
    const outside = (event) => { if (!root.current?.contains(event.target)) setOpen(false); };
    const escape = (event) => { if (event.key === 'Escape') { setOpen(false); trigger.current?.focus(); } };
    document.addEventListener('mousedown', outside); document.addEventListener('keydown', escape);
    return () => { document.removeEventListener('mousedown', outside); document.removeEventListener('keydown', escape); };
  }, [open]);

  const viewNotification = async (item) => {
    if (busy) return;
    setBusy(true); setError('');
    try {
      if (!item.readAt) {
        const updated = await markCandidateNotificationReadApi(item.id);
        setInbox((previous) => ({ content: previous.content.map(row => row.id === item.id ? updated : row), unreadCount: Math.max(0, previous.unreadCount - 1) }));
      }
      setOpen(false);
      navigate(item.link || '/candidate/profile?tab=applications');
    } catch (failure) { setError(failure.message); }
    finally { setBusy(false); }
  };

  if (!token) return null;
  return <div className="candidate-notifications" ref={root}>
    <button type="button" ref={trigger} className="candidate-notifications-trigger" aria-expanded={open} aria-controls="candidate-notification-inbox"
      aria-label={`Thông báo${inbox.unreadCount ? ` (${inbox.unreadCount} chưa đọc)` : ''}`}
      onClick={() => { setOpen(!open); if (!open) setRevision(value => value + 1); }}>
      <Bell size={18} aria-hidden="true" />
      {inbox.unreadCount > 0 && <span className="candidate-notifications-count" aria-hidden="true">{inbox.unreadCount > 99 ? '99+' : inbox.unreadCount}</span>}
    </button>
    {open && <section className="candidate-notifications-panel" id="candidate-notification-inbox" aria-label="Hộp thông báo">
      <header><h2>Thông báo</h2><button type="button" onClick={() => { setOpen(false); trigger.current?.focus(); }} aria-label="Đóng thông báo"><X size={18} /></button></header>
      {error && <div className="candidate-notifications-state" role="alert"><p>{error}</p><button type="button" onClick={() => setRevision(value => value + 1)}>Thử lại</button></div>}
      {loading ? <p className="candidate-notifications-state" role="status">Đang tải thông báo…</p>
        : inbox.content.length === 0 ? <p className="candidate-notifications-state">Chưa có thông báo mới.</p>
          : <ul>{inbox.content.map(item => <li key={item.id}>
            <button type="button" disabled={busy} className={`candidate-notification-item ${item.readAt ? '' : 'is-unread'}`} onClick={() => viewNotification(item)}>
              <strong>{item.title}</strong><span>{item.message}</span>
              <time dateTime={item.createdAt}>{new Date(item.createdAt).toLocaleString('vi-VN')}</time>
              {!item.readAt && <small>Chưa đọc</small>}
            </button>
          </li>)}</ul>}
    </section>}
  </div>;
}
