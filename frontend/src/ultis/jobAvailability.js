// JobResponse serializes UTC LocalDateTime without a timezone suffix.
export const parseJobDate = (value) => {
  if (!value) return null;
  const date = new Date(/[zZ]|[+-]\d{2}:\d{2}$/.test(value) ? value : `${value}Z`);
  return Number.isNaN(date.getTime()) ? null : date;
};

export const getJobAvailability = (job, now = Date.now()) => {
  const deadline = parseJobDate(job?.deadline);
  const expired = job?.status === 'expired' || Boolean(deadline && deadline.getTime() <= now);
  return {
    deadline,
    expired,
    canApply: job?.status === 'published' && !expired,
    label: expired ? 'Đã hết hạn' : 'Đã đóng tuyển dụng'
  };
};
