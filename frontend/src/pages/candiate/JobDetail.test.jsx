import React from 'react';
import { afterEach, beforeEach, expect, it, vi } from 'vitest';
import { act, cleanup, fireEvent, render, screen } from '@testing-library/react';
import { MemoryRouter, Route, Routes } from 'react-router-dom';
import JobDetail from './JobDetail';
import { AuthProvider } from '../../context/AuthContext';

let job, eligibility;
beforeEach(() => {
  localStorage.clear();
  eligibility = { canApply: true, applicationId: null };
  job = { id: 'job-1', title: 'Backend Developer', status: 'published', description: 'Build APIs', requirements: {} };
  vi.stubGlobal('fetch', vi.fn(async (url) => ({ ok: true, json: async () => url.includes('/applications/eligibility?') ? eligibility : job })));
});
afterEach(() => { cleanup(); vi.useRealTimers(); vi.unstubAllGlobals(); });
const mount = () => render(<AuthProvider><MemoryRouter initialEntries={['/candidate/jobs/job-1']}><Routes>
  <Route path="/candidate/jobs/:jobId" element={<JobDetail />} />
  <Route path="/cv" element={<p>Trang chọn CV</p>} />
</Routes></MemoryRouter></AuthProvider>);

const candidateLogin = () => {
  localStorage.setItem('token', 'candidate-token');
  localStorage.setItem('user', JSON.stringify({ role: 'candidate', email: 'candidate@test.invalid' }));
};

it('locks both actions for an existing application, including a rejected application', async () => {
  candidateLogin();
  eligibility = { canApply: false, applicationId: 'rejected-application' };
  mount();
  const buttons = await screen.findAllByRole('button', { name: 'Đã ứng tuyển' });
  expect(buttons).toHaveLength(2);
  buttons.forEach(button => { expect(button).toBeDisabled(); fireEvent.click(button); });
  expect(screen.queryByRole('link', { name: 'Ứng tuyển ngay' })).not.toBeInTheDocument();
  expect(screen.queryByText('Trang chọn CV')).not.toBeInTheDocument();
  expect(screen.getByRole('link', { name: 'Xem đơn đã ứng tuyển' })).toHaveAttribute('href', '/candidate/profile?tab=applications');
  expect(fetch).toHaveBeenCalledWith('/api/candidates/me/applications/eligibility?jobId=job-1', expect.any(Object));
});

it('allows a candidate to apply to a job they have not submitted to', async () => {
  candidateLogin(); mount();
  const links = await screen.findAllByRole('link', { name: 'Ứng tuyển ngay' });
  expect(links[0]).toHaveAttribute('href', '/cv?jobId=job-1');
});

it('rechecks an application submitted in another tab when returning to the detail page', async () => {
  candidateLogin(); mount();
  await screen.findAllByRole('link', { name: 'Ứng tuyển ngay' });
  eligibility = { canApply: false, applicationId: 'new-application' };
  fireEvent(window, new Event('focus'));
  const buttons = await screen.findAllByRole('button', { name: 'Đã ứng tuyển' });
  expect(buttons).toHaveLength(2);
});

it('blocks CV navigation on eligibility failure and supports retry', async () => {
  candidateLogin();
  const defaultFetch = fetch;
  vi.stubGlobal('fetch', vi.fn(async (url, options) => url.includes('/applications/eligibility?')
    ? { ok: false, status: 503, json: async () => ({ message: 'Không kiểm tra được đơn' }) }
    : defaultFetch(url, options)));
  mount();
  await screen.findByText('Không kiểm tra được đơn');
  expect(screen.getAllByRole('button', { name: 'Chưa thể ứng tuyển' })).toHaveLength(2);
  expect(screen.queryByRole('link', { name: 'Ứng tuyển ngay' })).not.toBeInTheDocument();
  vi.stubGlobal('fetch', defaultFetch);
  fireEvent.click(screen.getByRole('button', { name: 'Kiểm tra lại đơn ứng tuyển' }));
  await screen.findAllByRole('link', { name: 'Ứng tuyển ngay' });
});

it('shows an expired notice and disables both desktop and mobile actions without a CV link', async () => {
  job.deadline = new Date(Date.now() - 3600000).toISOString().replace('Z', '');
  mount();
  await screen.findByRole('heading', { name: 'Backend Developer' });
  expect(screen.getByRole('status')).toHaveTextContent('Đã hết hạn');
  const buttons = screen.getAllByRole('button', { name: 'Đã hết hạn' });
  expect(buttons).toHaveLength(2);
  buttons.forEach(button => { expect(button).toBeDisabled(); fireEvent.click(button); });
  expect(screen.queryByText('Trang chọn CV')).not.toBeInTheDocument();
  expect(screen.queryByRole('link', { name: 'Ứng tuyển ngay' })).not.toBeInTheDocument();
});

it('keeps an unexpired job open and preserves its ID when entering CV selection', async () => {
  job.deadline = new Date(Date.now() + 3600000).toISOString().replace('Z', '');
  mount();
  await screen.findByRole('heading', { name: 'Backend Developer' });
  const links = screen.getAllByRole('link', { name: 'Ứng tuyển ngay' });
  expect(links).toHaveLength(2);
  expect(links[0]).toHaveAttribute('href', '/cv?jobId=job-1');
  fireEvent.click(links[0]);
  expect(screen.getByText('Trang chọn CV')).toBeInTheDocument();
});

it('locks the actions if the deadline passes while the page stays open', async () => {
  vi.useFakeTimers();
  job.deadline = new Date(Date.now() + 1000).toISOString();
  mount();
  await act(async () => { await Promise.resolve(); });
  expect(screen.getAllByRole('link', { name: 'Ứng tuyển ngay' })).toHaveLength(2);
  await act(async () => { await vi.advanceTimersByTimeAsync(1001); });
  expect(screen.getByRole('status')).toHaveTextContent('Đã hết hạn');
  expect(screen.queryByRole('link', { name: 'Ứng tuyển ngay' })).not.toBeInTheDocument();
});

it('blocks jobs marked expired even if their deadline is missing', async () => {
  job.status = 'expired';
  mount();
  await screen.findByRole('heading', { name: 'Backend Developer' });
  expect(screen.getAllByRole('button', { name: 'Đã hết hạn' })).toHaveLength(2);
});
