import { beforeEach, describe, it, expect, vi } from 'vitest';
import { fireEvent, render, screen } from '@testing-library/react';
import React from 'react';
import App from './App';
import { loginApi } from './services/authService';

vi.mock('./services/authService', () => ({ loginApi: vi.fn(), registerApi: vi.fn() }));
vi.mock('./pages/candiate/CandidateProfile', () => ({
  default: () => <h1>Hồ sơ ứng viên kiểm thử</h1>,
}));

vi.mock('@react-three/fiber', async (importOriginal) => ({
  ...await importOriginal(),
  Canvas: () => <div data-testid="landing-canvas" />,
}));

describe('App Component', () => {
  beforeEach(() => {
    localStorage.clear();
    window.history.pushState({}, '', '/');
  });

  it('renders application without crashing', () => {
    const { container } = render(<App />);
    expect(container).toBeDefined();
  });

  it('redirects unauthenticated users from the CV page to login', async () => {
    window.history.pushState({}, '', '/cv');

    render(<App />);

    expect(
      await screen.findByRole('heading', { name: 'Chào mừng trở lại' })
    ).toBeInTheDocument();
    expect(window.location.pathname).toBe('/login');
  });

  it('sends guests to login when they click the create CV button', async () => {
    window.history.pushState({}, '', '/candidate');
    render(<App />);

    fireEvent.click(screen.getByRole('button', { name: 'Tạo CV' }));

    expect(
      await screen.findByRole('heading', { name: 'Chào mừng trở lại' })
    ).toBeInTheDocument();
    expect(window.location.pathname).toBe('/login');
  });

  it('allows authenticated users to open the CV page', async () => {
    localStorage.setItem('token', 'test-token');
    window.history.pushState({}, '', '/cv');

    render(<App />);

    expect(
      await screen.findByRole('heading', { name: 'Tải lên & Quản lý CV' })
    ).toBeInTheDocument();
    expect(window.location.pathname).toBe('/cv');
  });

  it('returns to the applications tab after logging in from an email link', async () => {
    window.history.pushState({}, '', '/candidate/profile?tab=applications&applicationId=abc123');
    loginApi.mockResolvedValueOnce({
      token: 'test-token', userId: 'candidate-test', email: 'candidate@example.test', role: 'candidate',
    });
    const { container } = render(<App />);

    expect(await screen.findByRole('heading', { name: 'Chào mừng trở lại' })).toBeInTheDocument();
    fireEvent.change(container.querySelector('input[type="email"]'), { target: { value: 'candidate@example.test' } });
    fireEvent.change(container.querySelector('input[type="password"]'), { target: { value: 'test-password' } });
    fireEvent.submit(container.querySelector('form'));

    expect(await screen.findByRole('heading', { name: 'Hồ sơ ứng viên kiểm thử' })).toBeInTheDocument();
    expect(window.location.pathname + window.location.search).toBe('/candidate/profile?tab=applications&applicationId=abc123');
  });
});
