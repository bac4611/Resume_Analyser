import React from 'react';
import { afterEach, beforeEach, expect, it, vi } from 'vitest';
import { cleanup, fireEvent, render, screen, waitFor } from '@testing-library/react';
import { MemoryRouter, Route, Routes, useLocation } from 'react-router-dom';
import { AuthProvider } from '../context/AuthContext';
import NotificationBell from './NotificationBell';

const notification = { id: 'interview:application-1', title: 'Lời mời phỏng vấn', message: 'Acme mời bạn phỏng vấn vị trí Java.', link: '/candidate/profile?tab=applications&applicationId=application-1', createdAt: '2026-12-06T00:00:00Z', readAt: null };
const json = (data) => ({ ok: true, status: 200, json: async () => data });
beforeEach(() => {
  localStorage.clear(); localStorage.setItem('token', 'candidate-token');
  localStorage.setItem('user', JSON.stringify({ role: 'candidate' }));
  vi.stubGlobal('fetch', vi.fn(async (url, options) => options.method === 'PATCH'
    ? json({ ...notification, readAt: '2026-12-06T00:01:00Z' }) : json({ content: [notification], unreadCount: 1 })));
});
afterEach(() => { cleanup(); vi.unstubAllGlobals(); localStorage.clear(); });
const ApplicationTarget = () => <><p>Đơn đã ứng tuyển</p><p>{useLocation().search}</p></>;
const mount = () => render(<AuthProvider><MemoryRouter><Routes><Route path="/" element={<NotificationBell />} /><Route path="/candidate/profile" element={<ApplicationTarget />} /></Routes></MemoryRouter></AuthProvider>);

it('shows unread invitations and marks only the opened notification as read', async () => {
  mount();
  fireEvent.click(await screen.findByRole('button', { name: 'Thông báo (1 chưa đọc)' }));
  await screen.findByText('Lời mời phỏng vấn');
  fireEvent.click(screen.getByRole('button', { name: /Lời mời phỏng vấn Acme/ }));
  await screen.findByText('Đơn đã ứng tuyển');
  expect(screen.getByText('?tab=applications&applicationId=application-1')).toBeInTheDocument();
  expect(fetch).toHaveBeenCalledWith('/api/candidates/me/notifications/interview%3Aapplication-1/read', expect.objectContaining({ method: 'PATCH', headers: { Authorization: 'Bearer candidate-token' } }));
});
it('shows a real empty inbox and supports closing with Escape', async () => {
  vi.stubGlobal('fetch', vi.fn(async () => json({ content: [], unreadCount: 0 })));
  mount();
  fireEvent.click(screen.getByRole('button', { name: 'Thông báo' }));
  await screen.findByText('Chưa có thông báo mới.');
  fireEvent.keyDown(document, { key: 'Escape' });
  await waitFor(() => expect(screen.queryByRole('region', { name: 'Hộp thông báo' })).not.toBeInTheDocument());
});
