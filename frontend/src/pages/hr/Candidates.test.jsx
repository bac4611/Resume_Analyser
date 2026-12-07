import React from 'react';
import { beforeEach, describe, expect, it, vi } from 'vitest';
import { render, screen, fireEvent, waitFor } from '@testing-library/react';
import CandidatesPage from './Candidates';
import * as api from '../../services/hrApplicationsService';

vi.mock('../../services/hrApplicationsService', () => ({
  getHrJobsApi: vi.fn(), getHrApplicationsApi: vi.fn(),
  updateHrApplicationStatusApi: vi.fn(), downloadHrCvApi: vi.fn(),
}));

describe('HR applications API integration', () => {
  beforeEach(() => vi.resetAllMocks());

  it.each(['applied', 'screening', 'shortlisted', 'interview', 'accepted', 'rejected'])('saves canonical status %s and reloads the persisted result', async (status) => {
    let storedStatus = status === 'applied' ? 'screening' : 'applied';
    api.getHrJobsApi.mockResolvedValue([{ id: 'job-id', title: 'Vị trí tuyển dụng' }]);
    api.getHrApplicationsApi.mockImplementation(async () => [{
      id: 'application-id', jobId: 'job-id', fullName: 'Ứng viên API', status: storedStatus,
      appliedAt: '2026-12-06T00:00:00Z'
    }]);
    api.updateHrApplicationStatusApi.mockImplementation(async (id, value) => {
      storedStatus = value; return { id, status: value };
    });
    const view = render(<CandidatesPage />);
    fireEvent.click(await screen.findByRole('button', { name: 'Xem chi tiết' }));
    fireEvent.change(screen.getByLabelText('Cập nhật Trạng thái *'), { target: { value: status } });
    fireEvent.click(screen.getByRole('button', { name: 'Lưu thay đổi' }));
    await screen.findByText(status === 'interview' ? 'Đã lưu trạng thái và tạo lời mời phỏng vấn.'
      : ['shortlisted', 'accepted', 'rejected'].includes(status) ? 'Đã lưu trạng thái và tạo thông báo kết quả cho ứng viên.' : 'Đã lưu trạng thái hồ sơ.');
    expect(api.updateHrApplicationStatusApi).toHaveBeenCalledWith('application-id', status);
    view.unmount();
    render(<CandidatesPage />);
    fireEvent.click(await screen.findByRole('button', { name: 'Xem chi tiết' }));
    expect(screen.getByLabelText('Cập nhật Trạng thái *')).toHaveValue(status);
  });

  it('keeps the existing status and drawer when saving fails', async () => {
    api.getHrJobsApi.mockResolvedValue([{ id: 'job-id', title: 'Vị trí tuyển dụng' }]);
    api.getHrApplicationsApi.mockResolvedValue([{ id: 'application-id', jobId: 'job-id', fullName: 'Ứng viên API', status: 'applied' }]);
    api.updateHrApplicationStatusApi.mockRejectedValue(new Error('Không thể lưu vào DB'));
    render(<CandidatesPage />);
    fireEvent.click(await screen.findByRole('button', { name: 'Xem chi tiết' }));
    fireEvent.change(screen.getByLabelText('Cập nhật Trạng thái *'), { target: { value: 'screening' } });
    fireEvent.click(screen.getByRole('button', { name: 'Lưu thay đổi' }));
    await screen.findByText('Không thể lưu vào DB');
    expect(screen.getAllByText('Ứng viên API').find((node) => node.closest('tr')).closest('tr')).toHaveTextContent('Chờ duyệt');
    expect(screen.getByRole('button', { name: 'Lưu thay đổi' })).not.toBeDisabled();
  });

  it('renders contact data without matching scores and downloads the submitted CV', async () => {
    api.getHrJobsApi.mockResolvedValue([{ id: 'job-id', title: 'Vị trí tuyển dụng' }]);
    api.getHrApplicationsApi.mockResolvedValue([{
      id: 'application-id', jobId: 'job-id', fullName: 'Ứng viên API',
      email: 'contact@example.test', phone: '0900000000', status: 'reviewing',
      appliedAt: '2026-10-25T00:00:00Z', cvUrl: '/api/hr/applications/application-id/cv/file',
    }]);
    api.downloadHrCvApi.mockResolvedValue();
    render(<CandidatesPage />);
    expect(await screen.findByText('contact@example.test')).toBeInTheDocument();
    expect(screen.getByText('0900000000')).toBeInTheDocument();
    expect(screen.queryByText(/matching/i)).not.toBeInTheDocument();
    expect(api.getHrApplicationsApi).toHaveBeenCalledWith('job-id');
    fireEvent.click(screen.getByRole('button', { name: 'Xem chi tiết' }));
    fireEvent.click(screen.getByRole('button', { name: 'Tải CV đã nộp' }));
    await waitFor(() => expect(api.downloadHrCvApi).toHaveBeenCalledWith('application-id'));
  });

  it('shows API errors without falling back to sample candidates', async () => {
    api.getHrJobsApi.mockRejectedValue(new Error('Không có quyền truy cập'));
    render(<CandidatesPage />);
    expect(await screen.findByText('Không có quyền truy cập')).toBeInTheDocument();
    expect(screen.queryByRole('button', { name: 'Xem chi tiết' })).not.toBeInTheDocument();
  });
});
