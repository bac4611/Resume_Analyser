import React from 'react';
import { afterEach, beforeEach, expect, it, vi } from 'vitest';
import { cleanup, fireEvent, render, screen, waitFor } from '@testing-library/react';
import { MemoryRouter } from 'react-router-dom';
import CVUploadPage from './index';

const cv = { _id: 'cv-1', source: { fileName: 'My-CV.pdf' }, canViewFile: true, createdAt: '2026-12-01' };
const page = (content) => ({ content, last: true, totalPages: 1 });
const json = (data, status = 200) => ({ ok: status < 400, status, json: async () => data });
let cvs, postStatus, hasProfile, jobDeadline, failCvs, canApply, appliedJobs;
beforeEach(() => {
  localStorage.setItem('token', 'test-token');
  cvs = [cv]; postStatus = 201; hasProfile = true; jobDeadline = null; failCvs = false; canApply = true;
  appliedJobs = new Set();
  vi.stubGlobal('fetch', vi.fn(async (url, options = {}) => {
    if (url.includes('/applications/eligibility?')) {
      const allowed = canApply && !appliedJobs.has(new URLSearchParams(url.split('?')[1]).get('jobId'));
      return json({ canApply: allowed, applicationId: allowed ? null : 'existing-1' });
    }
    if (/^\/api\/jobs\/job-[12]$/.test(url)) return json({ id: url.split('/').pop(), title: 'Java Developer', status: 'published', deadline: jobDeadline });
    if (url.endsWith('/profile')) {
      if (options.method === 'PUT') { hasProfile = true; return json({ fullName: 'Nguyễn An' }); }
      return hasProfile ? json({ fullName: 'Nguyễn An' }) : json({ code: 'PROFILE_NOT_FOUND', message: 'Chưa tạo hồ sơ' }, 404);
    }
    if (url.includes('/cvs?')) return failCvs ? json({ message: 'Không tải được danh sách CV' }, 503) : json(page(cvs));
    if (url === '/api/resumes/upload') {
      const uploaded = { ...cv, _id: 'cv-new', source: { fileName: 'New.pdf' } };
      cvs.push(uploaded);
      return json(uploaded, 201);
    }
    if (url.endsWith('/applications') && options.method === 'POST') {
      return postStatus === 201 ? json({ _id: 'application-1', status: 'applied' }, 201)
        : json({ code: 'ALREADY_APPLIED', message: 'Bạn đã ứng tuyển công việc này.' }, 409);
    }
    throw Error(`Unexpected request ${url}`);
  }));
});

it('blocks duplicate applications for the selected job', async () => {
  canApply = false;
  mount();
  fireEvent.click(await screen.findByRole('radio', { name: 'Chọn CV My-CV.pdf' }));
  await screen.findByText('Bạn đã ứng tuyển công việc này. Mỗi công việc chỉ được gửi một đơn, kể cả khi đơn đã bị từ chối hoặc đang chờ xử lý.');
  const submit = screen.getByRole('button', { name: 'Gửi đơn ứng tuyển' });
  expect(submit).toBeDisabled();
  fireEvent.click(submit);
  expect(fetch.mock.calls.some(([url, options]) => url.endsWith('/applications') && options?.method === 'POST')).toBe(false);
  expect(screen.getByRole('link', { name: 'Xem đơn đã ứng tuyển' })).toHaveAttribute('href', '/candidate/profile?tab=applications');
});

it('allows a different job even when the candidate already applied to another job', async () => {
  appliedJobs.add('job-1');
  mount('/cv?jobId=job-2');
  fireEvent.click(await screen.findByRole('radio', { name: 'Chọn CV My-CV.pdf' }));
  await waitFor(() => expect(screen.getByRole('button', { name: 'Gửi đơn ứng tuyển' })).not.toBeDisabled());
  fireEvent.click(screen.getByRole('button', { name: 'Gửi đơn ứng tuyển' }));
  await screen.findByText('Gửi đơn ứng tuyển thành công');
  expect(fetch).toHaveBeenCalledWith('/api/candidates/me/applications/eligibility?jobId=job-2', expect.any(Object));
  expect(fetch).toHaveBeenCalledWith('/api/candidates/me/applications', expect.objectContaining({ body: JSON.stringify({ jobId: 'job-2', cvId: 'cv-1' }) }));
});
afterEach(() => { cleanup(); vi.unstubAllGlobals(); localStorage.clear(); });
const mount = (url = '/cv?jobId=job-1') => render(<MemoryRouter initialEntries={[url]}><CVUploadPage /></MemoryRouter>);

it('selects an existing CV and submits the correct job and CV, then links to application history', async () => {
  mount();
  const radio = await screen.findByRole('radio', { name: 'Chọn CV My-CV.pdf' });
  const submit = screen.getByRole('button', { name: 'Gửi đơn ứng tuyển' });
  expect(submit).toBeDisabled();
  fireEvent.click(radio);
  fireEvent.click(submit);
  await screen.findByText('Gửi đơn ứng tuyển thành công');
  expect(fetch).toHaveBeenCalledWith('/api/candidates/me/applications', expect.objectContaining({
    method: 'POST', body: JSON.stringify({ jobId: 'job-1', cvId: 'cv-1' })
  }));
  expect(screen.getByRole('link', { name: 'Xem đơn đã ứng tuyển' })).toHaveAttribute('href', '/candidate/profile?tab=applications');
});

it('uploads a new CV, selects it, submits it and loads persisted CVs after remount', async () => {
  cvs = [];
  const view = mount();
  await screen.findByText('Chưa có bản CV nào được tải lên');
  const file = new File(['%PDF-1.4 test'], 'New.pdf', { type: 'application/pdf' });
  fireEvent.change(view.container.querySelector('input[type="file"]'), { target: { files: [file] } });
  expect(await screen.findByRole('radio', { name: 'Chọn CV New.pdf' })).toBeChecked();
  fireEvent.click(screen.getByRole('button', { name: 'Gửi đơn ứng tuyển' }));
  await screen.findByText('Gửi đơn ứng tuyển thành công');
  expect(fetch).toHaveBeenCalledWith('/api/candidates/me/applications', expect.objectContaining({ body: JSON.stringify({ jobId: 'job-1', cvId: 'cv-new' }) }));
  view.unmount();
  mount();
  await screen.findByRole('radio', { name: 'Chọn CV New.pdf' });
});

it('shows empty real data with no sample files or send action on CV management', async () => {
  cvs = []; mount('/cv');
  await screen.findByText('Chưa có bản CV nào được tải lên');
  expect(screen.queryByText(/Nguyen-Thanh-An/)).not.toBeInTheDocument();
  expect(screen.queryByRole('button', { name: 'Gửi đơn ứng tuyển' })).not.toBeInTheDocument();
});

it('shows duplicate rejection with a link to the existing applications', async () => {
  postStatus = 409; mount();
  fireEvent.click(await screen.findByRole('radio', { name: 'Chọn CV My-CV.pdf' }));
  fireEvent.click(screen.getByRole('button', { name: 'Gửi đơn ứng tuyển' }));
  await screen.findByText('Bạn đã ứng tuyển công việc này.');
  expect(screen.queryByText('Gửi đơn ứng tuyển thành công')).not.toBeInTheDocument();
  expect(screen.getByRole('link', { name: 'Xem đơn đã ứng tuyển' })).toBeInTheDocument();
});

it('lets a new candidate create their profile and continue uploading in the same job', async () => {
  hasProfile = false; cvs = []; const view = mount();
  const name = await screen.findByLabelText('Họ và tên');
  expect(view.container.querySelector('input[type="file"]')).toBeDisabled();
  fireEvent.change(name, { target: { value: 'Nguyễn An' } });
  fireEvent.click(screen.getByRole('button', { name: 'Lưu và tiếp tục' }));
  await waitFor(() => expect(view.container.querySelector('input[type="file"]')).not.toBeDisabled());
  expect(screen.getByText('Java Developer')).toBeInTheDocument();
});

it('keeps a job accepting applications until its UTC deadline, and blocks expired jobs', async () => {
  jobDeadline = new Date(Date.now() + 3600000).toISOString().replace('Z', '');
  const view = mount();
  fireEvent.click(await screen.findByRole('radio', { name: 'Chọn CV My-CV.pdf' }));
  await waitFor(() => expect(screen.getByRole('button', { name: 'Gửi đơn ứng tuyển' })).not.toBeDisabled());
  view.unmount();
  jobDeadline = new Date(Date.now() - 3600000).toISOString().replace('Z', '');
  mount();
  await screen.findByText('Tin tuyển dụng đã đóng hoặc hết hạn nhận hồ sơ.');
  expect(screen.getByRole('button', { name: 'Gửi đơn ứng tuyển' })).toBeDisabled();
});

it('shows loading failures without sample CVs and allows retry', async () => {
  failCvs = true; mount();
  await screen.findByText('Không tải được danh sách CV');
  expect(screen.queryByRole('radio')).not.toBeInTheDocument();
  expect(screen.getByRole('button', { name: 'Gửi đơn ứng tuyển' })).toBeDisabled();
  failCvs = false;
  fireEvent.click(screen.getByRole('button', { name: 'Thử tải lại' }));
  await screen.findByRole('radio', { name: 'Chọn CV My-CV.pdf' });
});
