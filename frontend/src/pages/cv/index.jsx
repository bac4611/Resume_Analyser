import React, { useState, useEffect, useRef } from 'react';
import { Link, useLocation, useNavigate, useSearchParams } from 'react-router-dom';
import {
  validateResumeFile,
  uploadResumeApi
} from '../../services/resumeService';
import { createApplicationApi, getApplicationEligibilityApi, getCandidateCvsApi, getCandidateProfileApi, updateCandidateProfileApi } from '../../services/candidateService';
import { getJobDetailApi } from '../../services/jobsService';
import { getJobAvailability } from '../../ultis/jobAvailability';
import './index.css';

/**
 * Định dạng dung lượng tệp sang MB/KB theo chuẩn tiếng Việt (dấu phẩy thập phân)
 */
const formatFileSize = (bytes) => {
  if (!bytes || bytes <= 0) return '0 KB';
  const mb = bytes / (1024 * 1024);
  if (mb >= 0.1) {
    return `${mb.toFixed(1).replace('.', ',')} MB`;
  }
  const kb = Math.max(1, Math.round(bytes / 1024));
  return `${kb} KB`;
};

/**
 * Định dạng ngày tải lên ngắn gọn (bỏ năm nếu trong năm hiện tại)
 */
const formatUploadedDate = (isoString) => {
  if (!isoString) return 'Hôm nay';
  const date = new Date(isoString);
  if (Number.isNaN(date.getTime())) return 'Hôm nay';
  const day = String(date.getDate()).padStart(2, '0');
  const month = String(date.getMonth() + 1).padStart(2, '0');
  return `${day}/${month}`;
};

/**
 * Cắt tên tệp ở GIỮA, giữ lại ~8 ký tự cuối của phần tên + đuôi .pdf (luật T14)
 */
const splitFileNameMiddle = (fileName = '') => {
  const threshold = 36;
  if (fileName.length <= threshold) {
    return {
      isTruncated: false,
      head: fileName,
      tail: ''
    };
  }

  const dotIndex = fileName.lastIndexOf('.');
  const ext = dotIndex !== -1 ? fileName.slice(dotIndex) : '';
  const baseName = dotIndex !== -1 ? fileName.slice(0, dotIndex) : fileName;

  const tailChars = Math.min(8, Math.max(4, baseName.length - 10));
  const tail = `${baseName.slice(-tailChars)}${ext}`;
  const head = baseName.slice(0, baseName.length - tailChars);

  return {
    isTruncated: true,
    head,
    tail
  };
};

const CVUploadPage = () => {
  const navigate = useNavigate();
  const location = useLocation();
  const [searchParams] = useSearchParams();
  const jobId = searchParams.get('jobId');
  const fileInputRef = useRef(null);
  const dropzoneLabelRef = useRef(null);

  const [fileItems, setFileItems] = useState([]);
  const [loading, setLoading] = useState(true);
  const [loadError, setLoadError] = useState(null);
  const [revision, setRevision] = useState(0);
  const [job, setJob] = useState(null);
  const [jobError, setJobError] = useState('');
  const [selectedCvId, setSelectedCvId] = useState('');
  const [submitting, setSubmitting] = useState(false);
  const submittingRef = useRef(false);
  const [submitError, setSubmitError] = useState(null);
  const [submitted, setSubmitted] = useState(false);
  const [eligibility, setEligibility] = useState(null);
  const [eligibilityError, setEligibilityError] = useState('');
  const [needsProfile, setNeedsProfile] = useState(false);
  const [fullName, setFullName] = useState('');
  const [savingProfile, setSavingProfile] = useState(false);
  const [profileError, setProfileError] = useState('');
  const [isDragging, setIsDragging] = useState(false);
  const [toastMessage, setToastMessage] = useState(null);

  // Tự động đồng bộ danh sách CV thật từ Backend nếu đã đăng nhập
  useEffect(() => {
    let isMounted = true;
    setLoading(true);
    setLoadError(null);
    // Load every page so an older CV can also be selected.
    const loadCvs = async () => {
      try {
        await getCandidateProfileApi();
        if (isMounted) setNeedsProfile(false);
      } catch (err) {
        if (err.code !== 'PROFILE_NOT_FOUND') throw err;
        if (isMounted) setNeedsProfile(true);
        return [];
      }
      let page = 0;
      const items = [];
      let result;
      do {
        result = await getCandidateCvsApi({ page, size: 100 });
        items.push(...result.content);
        page++;
      } while (!result.last && page < result.totalPages);
      return items;
    };
    loadCvs().then((serverList) => {
        if (!isMounted) return;
        const mapped = serverList.map((item) => ({
          id: item._id,
          originalFileName: item.source?.fileName || item.title,
          fileSize: null,
          canSelect: item.canViewFile,
          status: 'uploaded',
          progress: 100,
          uploadedAtLabel: formatUploadedDate(item.createdAt),
          errorMessage: null,
          fileObject: null
        }));
        setFileItems(mapped);
      })
      .catch((err) => { if (isMounted) setLoadError(err); })
      .finally(() => { if (isMounted) setLoading(false); });

    return () => {
      isMounted = false;
    };
  }, [revision]);

  useEffect(() => {
    let current = true;
    setJob(null);
    setJobError('');
    setSubmitted(false);
    setSubmitError(null);
    if (jobId) {
      getJobDetailApi(jobId)
        .then((data) => { if (current) setJob(data); })
        .catch((err) => { if (current) setJobError(err.message); });
    }
    return () => { current = false; };
  }, [jobId]);

  useEffect(() => {
    let current = true;
    setEligibility(null);
    setEligibilityError('');
    if (jobId) getApplicationEligibilityApi(jobId)
      .then((result) => { if (current) setEligibility(result); })
      .catch((err) => { if (current) setEligibilityError(err.message); });
    return () => { current = false; };
  }, [jobId, revision]);

  const jobClosed = job && !getJobAvailability(job).canApply;
  const uploading = fileItems.some((item) => item.status === 'uploading');
  const selectedCv = fileItems.find((item) => item.id === selectedCvId
    && item.status === 'uploaded' && item.canSelect);

  const sendApplication = async (event) => {
    event.preventDefault();
    if (!job || !selectedCv || !eligibility?.canApply || jobClosed || uploading || submittingRef.current || submitted) return;
    submittingRef.current = true;
    setSubmitting(true);
    setSubmitError(null);
    try {
      await createApplicationApi({ jobId, cvId: selectedCvId });
      setSubmitted(true);
    } catch (err) {
      setSubmitError(err);
      if (err.code === 'ALREADY_APPLIED') setEligibility({ canApply: false });
    } finally {
      submittingRef.current = false;
      setSubmitting(false);
    }
  };

  const saveProfile = async (event) => {
    event.preventDefault();
    setSavingProfile(true);
    setProfileError('');
    try {
      await updateCandidateProfileApi({ fullName: fullName.trim(), phone: '', location: { city: '', country: '' } });
      setRevision((value) => value + 1);
    } catch (err) { setProfileError(err.message); }
    finally { setSavingProfile(false); }
  };

  const showToast = (msg) => {
    setToastMessage(msg);
    setTimeout(() => {
      setToastMessage((prev) => (prev === msg ? null : prev));
    }, 3500);
  };

  // Thực thi tải 1 tệp lên Backend
  const startUploadItem = async (itemId, file) => {
    setFileItems((prev) =>
      prev.map((it) =>
        it.id === itemId
          ? { ...it, status: 'uploading', progress: 28, errorMessage: null }
          : it
      )
    );

    const progressTimer = setInterval(() => {
      setFileItems((prev) =>
        prev.map((it) =>
          it.id === itemId && it.status === 'uploading'
            ? { ...it, progress: Math.min(88, it.progress + 15) }
            : it
        )
      );
    }, 180);

    try {
      const created = await uploadResumeApi(file);
      clearInterval(progressTimer);

      setFileItems((prev) =>
        prev.map((it) =>
          it.id === itemId
            ? {
              ...it,
              id: created.id || created._id || itemId,
              originalFileName: created.originalFileName || created.source?.fileName || file.name,
              fileSize: created.fileSize || file.size,
              canSelect: created.canViewFile,
              status: 'uploaded',
              progress: 100,
              uploadedAtLabel: formatUploadedDate(created.uploadedAt || created.createdAt),
              errorMessage: null
            }
            : it
        )
      );
      if (jobId) setSelectedCvId(created._id || created.id);
      showToast('Đã tải lên 1 bản CV');
    } catch (err) {
      clearInterval(progressTimer);
      setFileItems((prev) =>
        prev.map((it) =>
          it.id === itemId
            ? {
              ...it,
              status: 'error',
              progress: 0,
              isAuthError: err.status === 401,
              errorMessage:
                err.message || 'Không tải được tệp lên máy chủ'
            }
            : it
        )
      );
    }
  };

  // Xử lý danh sách tệp khi người dùng chọn hoặc kéo thả
  const processSelectedFiles = async (fileList) => {
    if (loading || loadError || needsProfile || submittingRef.current || submitted) return;
    const files = Array.from(fileList || []);
    if (files.length === 0) return;

    for (const file of files) {
      const tempId = `local-${Date.now()}-${crypto.randomUUID()}`;
      const validation = await validateResumeFile(file);

      if (!validation.valid) {
        setFileItems((prev) => [
          ...prev,
          {
            id: tempId,
            originalFileName: file.name || 'Tep_khong_hop_le',
            fileSize: file.size || 0,
            status: 'rejected',
            progress: 0,
            uploadedAtLabel: null,
            errorMessage: validation.error,
            fileObject: null
          }
        ]);
      } else {
        setFileItems((prev) => [
          ...prev,
          {
            id: tempId,
            originalFileName: file.name,
            fileSize: file.size,
            status: 'uploading',
            progress: 15,
            uploadedAtLabel: null,
            errorMessage: null,
            fileObject: file
          }
        ]);
        startUploadItem(tempId, file);
      }
    }

    if (fileInputRef.current) {
      fileInputRef.current.value = '';
    }
  };

  const handleFileChange = (e) => {
    processSelectedFiles(e.target.files);
  };

  const handleDragEnter = (e) => {
    e.preventDefault();
    e.stopPropagation();
    setIsDragging(true);
  };

  const handleDragOver = (e) => {
    e.preventDefault();
    e.stopPropagation();
    if (!isDragging) setIsDragging(true);
  };

  const handleDragLeave = (e) => {
    e.preventDefault();
    e.stopPropagation();
    if (e.currentTarget.contains(e.relatedTarget)) return;
    setIsDragging(false);
  };

  const handleDrop = (e) => {
    e.preventDefault();
    e.stopPropagation();
    setIsDragging(false);
    processSelectedFiles(e.dataTransfer.files);
  };

  // Xoá dòng tệp lỗi và giữ focus hợp lệ.
  const handleRemoveItem = (id) => {
    setFileItems((prev) => prev.filter((item) => item.id !== id));
    requestAnimationFrame(() => {
      dropzoneLabelRef.current?.focus();
    });
  };

  const handleRetryItem = (item) => {
    if (item.isAuthError) {
      navigate('/login', { state: { from: location } });
      return;
    }
    if (item.fileObject) {
      startUploadItem(item.id, item.fileObject);
    }
  };

  return (
    <div className="cv-upload-page">
      <div className="cv-upload-container">
        {/* Đầu trang: Đúng một thẻ h1 */}
        <header className="cv-page-header">
          <h1 className="cv-page-title">{jobId ? 'Ứng tuyển công việc' : 'Tải lên & Quản lý CV'}</h1>
          <p className="cv-page-subtitle">
            {jobId ? 'Chọn CV đã có hoặc tải CV mới, sau đó gửi đơn ứng tuyển.' : 'Tải và quản lý CV định dạng PDF. Chọn một công việc để gửi đơn ứng tuyển.'}
          </p>
        </header>

        {jobId && <section className="cv-application-context" aria-label="Công việc ứng tuyển">
          {jobError ? <p role="alert">{jobError}</p> : !job ? <p role="status">Đang tải công việc…</p> : <>
            <h2>{job.title}</h2>
            <Link to={`/candidate/jobs/${encodeURIComponent(jobId)}`}>Xem lại tin tuyển dụng</Link>
            {jobClosed && <p role="alert">Tin tuyển dụng đã đóng hoặc hết hạn nhận hồ sơ.</p>}
          </>}
          <Link to="/candidate">Chọn công việc khác</Link>
        </section>}

        {submitted ? <section className="cv-upload-card cv-application-result" role="status">
          <h2>Gửi đơn ứng tuyển thành công</h2>
          <p>Hồ sơ của bạn đã được gửi cho vị trí {job?.title}.</p>
          <Link className="btn btn-primary" to="/candidate/profile?tab=applications">Xem đơn đã ứng tuyển</Link>
          <Link to="/candidate">Tiếp tục tìm việc</Link>
        </section> : <>
        {needsProfile && <form className="cv-profile-form" onSubmit={saveProfile}>
          <p>Thêm họ tên để tạo hồ sơ ứng viên trước khi tải CV.</p>
          <label htmlFor="candidate-full-name">Họ và tên</label>
          <input id="candidate-full-name" required maxLength={120} value={fullName} onChange={(event) => setFullName(event.target.value)} />
          {profileError && <p role="alert">{profileError}</p>}
          <button type="submit" className="btn btn-primary" disabled={savingProfile}>{savingProfile ? 'Đang lưu…' : 'Lưu và tiếp tục'}</button>
        </form>}
        {loadError && <div className="cv-load-error" role="alert">
          <p>{loadError.message}</p>
          {loadError.status === 401 ? <button className="btn btn-secondary" onClick={() => navigate('/login', { state: { from: location } })}>Đăng nhập lại</button>
            : <button className="btn btn-secondary" onClick={() => setRevision((value) => value + 1)}>Thử tải lại</button>}
        </div>}

        {/* Card duy nhất: Khung kéo thả ở trên, danh sách tệp ở dưới (components/file-upload.md) */}
        <section className="cv-upload-card" aria-label="Khu vực tải tệp CV">
          <label
            ref={dropzoneLabelRef}
            tabIndex={0}
            className={`cv-dropzone ${isDragging ? 'is-dragging' : ''}`}
            aria-disabled={loading || Boolean(loadError) || needsProfile || submitting}
            onDragEnter={handleDragEnter}
            onDragOver={handleDragOver}
            onDragLeave={handleDragLeave}
            onDrop={handleDrop}
            onKeyDown={(e) => {
              if (e.key === 'Enter' || e.key === ' ') {
                e.preventDefault();
                fileInputRef.current?.click();
              }
            }}
          >
            <input
              ref={fileInputRef}
              type="file"
              accept=".pdf,application/pdf"
              multiple
              disabled={loading || Boolean(loadError) || needsProfile || submitting}
              className="cv-sr-only"
              onChange={handleFileChange}
            />

            <p className="cv-dropzone-title">
              {needsProfile ? 'Hoàn tất họ tên để tải CV' : isDragging ? 'Thả tệp để tải lên' : 'Kéo thả tài liệu CV vào đây'}
            </p>
            <p className="cv-dropzone-hint">
              Định dạng PDF (.pdf). Tối đa 5 MB mỗi tệp
            </p>

            {/* Span mang dáng nút viền h-9 có icon upload, không dùng <button> bên trong <label> */}
            <span className="cv-dropzone-btn">
              <svg
                className="cv-dropzone-btn-icon"
                width="16"
                height="16"
                viewBox="0 0 24 24"
                fill="none"
                stroke="currentColor"
                strokeWidth="2"
                strokeLinecap="round"
                strokeLinejoin="round"
                aria-hidden="true"
              >
                <path d="M21 15v4a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2v-4" />
                <polyline points="17 8 12 3 7 8" />
                <line x1="12" y1="3" x2="12" y2="15" />
              </svg>
              <span>Chọn tệp PDF</span>
            </span>
          </label>

          {/* Danh sách tệp CV */}
          {loading ? <p role="status">Đang tải danh sách CV…</p> : !loadError && fileItems.length === 0 ? (
            <p className="cv-empty-text">Chưa có bản CV nào được tải lên</p>
          ) : (
            <ul className="cv-file-list" aria-label="Danh sách tệp CV">
              {fileItems.map((item) => {
                const { isTruncated, head, tail } = splitFileNameMiddle(
                  item.originalFileName
                );

                return (
                  <li key={item.id} className="cv-file-row">
                    {jobId && item.status === 'uploaded' && <label className="cv-select-control"><input
                      type="radio" name="applicationCv" value={item.id}
                      aria-label={`Chọn CV ${item.originalFileName}`}
                      checked={selectedCvId === item.id}
                      disabled={!item.canSelect || submitting}
                      onChange={() => setSelectedCvId(item.id)}
                    /><span className="cv-sr-only">Chọn CV {item.originalFileName}</span></label>}
                    {/* Icon file-text: 20px, 1 màu trung tính, đường viền tờ giấy khép kín */}
                    <svg
                      className="cv-file-icon"
                      width="20"
                      height="20"
                      viewBox="0 0 24 24"
                      fill="none"
                      stroke="currentColor"
                      strokeWidth="1.75"
                      strokeLinecap="round"
                      strokeLinejoin="round"
                      aria-hidden="true"
                    >
                      <path d="M14 2H6a2 2 0 0 0-2 2v16a2 2 0 0 0 2 2h12a2 2 0 0 0 2-2V8z" />
                      <polyline points="14 2 14 8 20 8" />
                      <line x1="16" y1="13" x2="8" y2="13" />
                      <line x1="16" y1="17" x2="8" y2="17" />
                      <line x1="10" y1="9" x2="8" y2="9" />
                    </svg>

                    <div className="cv-file-body">
                      <div className="cv-file-top">
                        <p
                          className="cv-file-name"
                          title={isTruncated ? item.originalFileName : undefined}
                        >
                          <span className="cv-file-name-head">{head}</span>
                          {tail && (
                            <span className="cv-file-name-tail">{tail}</span>
                          )}
                        </p>

                        {item.status === 'uploading' && (
                          <p className="cv-file-percent">{item.progress}%</p>
                        )}
                      </div>

                      {/* Tầng dưới cao cố định min-h-5 (20px): chứa THANH hoặc MỘT DÒNG CHỮ */}
                      <div className="cv-file-bottom">
                        {item.status === 'uploading' && (
                          <div
                            role="progressbar"
                            aria-valuenow={item.progress}
                            aria-valuemin={0}
                            aria-valuemax={100}
                            aria-label={`Đang tải ${item.originalFileName}`}
                            className="cv-progress-track"
                          >
                            <div
                              className="cv-progress-fill"
                              style={{ width: `${item.progress}%` }}
                            />
                          </div>
                        )}

                        {item.status === 'waiting' && (
                          <p className="cv-file-meta">
                            Đang chờ · {formatFileSize(item.fileSize)}
                          </p>
                        )}

                        {item.status === 'uploaded' && (
                          <p className="cv-file-meta">
                            <svg
                              className="cv-status-check"
                              width="14"
                              height="14"
                              viewBox="0 0 24 24"
                              fill="none"
                              stroke="currentColor"
                              strokeWidth="2.25"
                              strokeLinecap="round"
                              strokeLinejoin="round"
                              aria-hidden="true"
                            >
                              <circle cx="12" cy="12" r="10" />
                              <path d="m9 12 2 2 4-4" />
                            </svg>
                            <span>
                              {item.canSelect ? 'Đã tải xong' : 'Tệp không khả dụng'}{item.fileSize ? ` · ${formatFileSize(item.fileSize)}` : ''}
                              {item.uploadedAtLabel
                                ? ` · ${item.uploadedAtLabel}`
                                : ''}
                            </span>
                          </p>
                        )}

                        {item.status === 'rejected' && (
                          <p className="cv-file-error">{item.errorMessage}</p>
                        )}

                        {item.status === 'error' && (
                          <p className="cv-file-error-row">
                            <span className="cv-file-error">
                              {item.errorMessage}
                            </span>
                            <span className="cv-file-dot" aria-hidden="true">
                              {' · '}
                            </span>
                            <button
                              type="button"
                              className="cv-retry-link"
                              onClick={() => handleRetryItem(item)}
                            >
                              {item.isAuthError ? 'Đăng nhập' : 'Thử lại'}
                            </button>
                          </p>
                        )}
                      </div>
                    </div>

                    {/* Cột phải rộng cố định 32px (w-8) ở mọi dòng để giữ thẳng cột */}
                    <div className="cv-file-action">
                      {item.status !== 'uploaded' && item.status !== 'uploading' && (
                        <button
                          type="button"
                          className="cv-remove-btn"
                          onClick={() => handleRemoveItem(item.id)}
                          aria-label={
                            item.status === 'uploading'
                              ? `Huỷ tải ${item.originalFileName}`
                              : `Bỏ tệp ${item.originalFileName}`
                          }
                        >
                          <svg
                            width="16"
                            height="16"
                            viewBox="0 0 24 24"
                            fill="none"
                            stroke="currentColor"
                            strokeWidth="2"
                            strokeLinecap="round"
                            strokeLinejoin="round"
                            aria-hidden="true"
                          >
                            <line x1="18" y1="6" x2="6" y2="18" />
                            <line x1="6" y1="6" x2="18" y2="18" />
                          </svg>
                        </button>
                      )}
                    </div>
                  </li>
                );
              })}
            </ul>
          )}
        </section>
        {jobId ? <form className="cv-application-footer" onSubmit={sendApplication}>
          {eligibilityError ? <div role="alert"><p>{eligibilityError}</p><button type="button" className="btn btn-secondary" onClick={() => setRevision((value) => value + 1)}>Kiểm tra lại quyền ứng tuyển</button></div>
            : !eligibility ? <p role="status">Đang kiểm tra đơn ứng tuyển cho công việc này…</p>
            : !eligibility.canApply && !submitError && <div role="alert"><p>Bạn đã ứng tuyển công việc này. Mỗi công việc chỉ được gửi một đơn, kể cả khi đơn đã bị từ chối hoặc đang chờ xử lý.</p><Link to="/candidate/profile?tab=applications">Xem đơn đã ứng tuyển</Link></div>}
          {submitError && <div role="alert"><p>{submitError.message}</p>
            {submitError.status === 401 && <button type="button" className="btn btn-secondary" onClick={() => navigate('/login', { state: { from: location } })}>Đăng nhập lại</button>}
            {submitError.code === 'ALREADY_APPLIED' && <Link to="/candidate/profile?tab=applications">Xem đơn đã ứng tuyển</Link>}
          </div>}
          <p>{selectedCv ? `CV sẽ gửi: ${selectedCv.originalFileName}` : 'Vui lòng chọn một CV để gửi ứng tuyển.'}</p>
          <button className="btn btn-primary" type="submit" disabled={!job || !eligibility?.canApply || jobClosed || !selectedCv || submitting || uploading || loading || Boolean(loadError)}>
            {submitting ? 'Đang gửi hồ sơ…' : 'Gửi đơn ứng tuyển'}
          </button>
        </form> : <div className="cv-application-footer"><Link className="btn btn-primary" to="/candidate">Tìm việc để ứng tuyển</Link><Link to="/candidate/profile?tab=resumes">Xem CV trong hồ sơ</Link></div>}
        </>}
      </div>

      {/* Toast thông báo khi hoàn tất lượt tải */}
      {toastMessage && (
        <div className="cv-toast" role="status" aria-live="polite">
          <svg
            className="cv-toast-icon"
            width="16"
            height="16"
            viewBox="0 0 24 24"
            fill="none"
            stroke="currentColor"
            strokeWidth="2.25"
            strokeLinecap="round"
            strokeLinejoin="round"
            aria-hidden="true"
          >
            <circle cx="12" cy="12" r="10" />
            <path d="m9 12 2 2 4-4" />
          </svg>
          <span>{toastMessage}</span>
        </div>
      )}
    </div>
  );
};

export default CVUploadPage;
