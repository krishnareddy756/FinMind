import React, { useState } from 'react';
import { FinMindApiError } from '../../shared/api/httpClient';
import {
  expenseApi,
  type DuplicateResolutionAction,
  type ImportBatchDto,
  type ImportCommitResponse,
  type ImportPreviewResponse,
} from './expenseApi';

interface CsvImportSectionProps {
  recentBatches: ImportBatchDto[];
  onImportCommitted: () => Promise<void>;
}

function guessHeader(headers: string[], patterns: RegExp[]): string {
  for (const rx of patterns) {
    const match = headers.find((h) => rx.test(h.trim()));
    if (match) {
      return match;
    }
  }
  return '';
}

function triggerCsvDownload(filename: string, csvContent: string): void {
  if (typeof URL === 'undefined' || typeof URL.createObjectURL !== 'function') {
    return;
  }
  const blob = new Blob([csvContent], { type: 'text/csv;charset=utf-8' });
  const objectUrl = URL.createObjectURL(blob);
  const anchor = document.createElement('a');
  anchor.href = objectUrl;
  anchor.download = filename;
  document.body.appendChild(anchor);
  anchor.click();
  document.body.removeChild(anchor);
  URL.revokeObjectURL(objectUrl);
}

export const CsvImportSection: React.FC<CsvImportSectionProps> = ({
  recentBatches,
  onImportCommitted,
}) => {
  const [selectedFile, setSelectedFile] = useState<File | null>(null);
  const [activeBatch, setActiveBatch] = useState<ImportBatchDto | null>(null);
  const [preview, setPreview] = useState<ImportPreviewResponse | null>(null);
  const [commitResult, setCommitResult] = useState<ImportCommitResponse | null>(null);
  const [busyStep, setBusyStep] = useState<'upload' | 'map' | 'commit' | 'rejections' | null>(null);
  const [errorText, setErrorText] = useState<string | null>(null);
  const [statusFilter, setStatusFilter] = useState<
    'ALL' | 'ACCEPTED' | 'DUPLICATE_CANDIDATE' | 'REJECTED'
  >('ALL');

  // Column mapping state
  const [localeUsed, setLocaleUsed] = useState<'en-IN' | 'en-US'>('en-IN');
  const [defaultCurrency, setDefaultCurrency] = useState('INR');
  const [dateColumn, setDateColumn] = useState('');
  const [amountColumn, setAmountColumn] = useState('');
  const [txTypeColumn, setTxTypeColumn] = useState('');
  const [categoryColumn, setCategoryColumn] = useState('');
  const [merchantColumn, setMerchantColumn] = useState('');
  const [noteColumn, setNoteColumn] = useState('');
  const [currencyColumn, setCurrencyColumn] = useState('');

  // Explicit commit state
  const [acknowledgeRejected, setAcknowledgeRejected] = useState(false);
  const [duplicateChoices, setDuplicateChoices] = useState<
    Record<string, DuplicateResolutionAction>
  >({});

  const handleUpload = async (event: React.FormEvent) => {
    event.preventDefault();
    setErrorText(null);
    setCommitResult(null);
    if (!selectedFile) {
      setErrorText('Please choose a UTF-8 .csv statement file first.');
      return;
    }
    setBusyStep('upload');
    try {
      const uploaded = await expenseApi.uploadImportCsv(selectedFile);
      setActiveBatch(uploaded);
      setPreview(null);
      setAcknowledgeRejected(false);
      setDuplicateChoices({});

      const hdrs = uploaded.detectedHeaders;
      setDateColumn(guessHeader(hdrs, [/^date$/i, /txn.*date/i, /transaction.*date/i, /date/i]));
      setAmountColumn(guessHeader(hdrs, [/^amount$/i, /amt/i, /value/i]));
      setTxTypeColumn(guessHeader(hdrs, [/^type$/i, /tx.*type/i, /dr.*cr/i, /flow/i]));
      setCategoryColumn(guessHeader(hdrs, [/category/i, /^cat$/i]));
      setMerchantColumn(guessHeader(hdrs, [/merchant/i, /payee/i, /description/i, /narration/i]));
      setNoteColumn(guessHeader(hdrs, [/note/i, /memo/i, /remark/i]));
      setCurrencyColumn(guessHeader(hdrs, [/currency/i, /^curr$/i]));
    } catch (err) {
      setErrorText(
        err instanceof FinMindApiError ? err.problem.detail : 'Failed to upload CSV file.',
      );
    } finally {
      setBusyStep(null);
    }
  };

  const handleMapAndPreview = async (event: React.FormEvent) => {
    event.preventDefault();
    if (!activeBatch) {
      return;
    }
    if (!dateColumn || !amountColumn) {
      setErrorText('Both Date column and Amount column mappings are required.');
      return;
    }
    setErrorText(null);
    setBusyStep('map');
    try {
      const mapped = await expenseApi.configureImportMapping(activeBatch.importId, {
        localeUsed,
        defaultCurrency,
        columnMapping: {
          dateColumn,
          amountColumn,
          txTypeColumn: txTypeColumn || null,
          categoryColumn: categoryColumn || null,
          merchantColumn: merchantColumn || null,
          noteColumn: noteColumn || null,
          currencyColumn: currencyColumn || null,
        },
      });
      setActiveBatch(mapped);
      const previewData = await expenseApi.getImportPreview(mapped.importId, undefined, 0, 100);
      setPreview(previewData);
      setStatusFilter('ALL');

      const defaults: Record<string, DuplicateResolutionAction> = {};
      for (const row of previewData.items) {
        if (row.rowStatus === 'DUPLICATE_CANDIDATE') {
          defaults[row.stagedRowId] = 'SKIP_DUPLICATE';
        }
      }
      setDuplicateChoices(defaults);
    } catch (err) {
      setErrorText(
        err instanceof FinMindApiError
          ? err.problem.detail
          : 'Failed to validate and stage CSV preview.',
      );
    } finally {
      setBusyStep(null);
    }
  };

  const handleFilterPreview = async (
    nextFilter: 'ALL' | 'ACCEPTED' | 'DUPLICATE_CANDIDATE' | 'REJECTED',
  ) => {
    if (!activeBatch) {
      return;
    }
    setStatusFilter(nextFilter);
    setErrorText(null);
    try {
      const previewData = await expenseApi.getImportPreview(
        activeBatch.importId,
        nextFilter === 'ALL' ? undefined : nextFilter,
        0,
        100,
      );
      setPreview(previewData);
    } catch (err) {
      setErrorText(
        err instanceof FinMindApiError ? err.problem.detail : 'Unable to filter preview rows.',
      );
    }
  };

  const handleDownloadRejections = async () => {
    if (!activeBatch) {
      return;
    }
    setBusyStep('rejections');
    setErrorText(null);
    try {
      const csvText = await expenseApi.downloadImportRejectionsCsv(activeBatch.importId);
      triggerCsvDownload(`finmind-import-${activeBatch.importId}-rejections.csv`, csvText);
    } catch (err) {
      setErrorText(
        err instanceof FinMindApiError
          ? err.problem.detail
          : 'Unable to download rejection report.',
      );
    } finally {
      setBusyStep(null);
    }
  };

  const handleExplicitCommit = async () => {
    if (!activeBatch) {
      return;
    }
    if (activeBatch.rejectedRows > 0 && !acknowledgeRejected) {
      setErrorText(
        'Please acknowledge that rejected rows will not be imported before confirming commit.',
      );
      return;
    }
    setErrorText(null);
    setBusyStep('commit');
    try {
      const resolutions = Object.entries(duplicateChoices).map(([stagedRowId, action]) => ({
        stagedRowId,
        action,
      }));
      const committed = await expenseApi.commitImportBatch(activeBatch.importId, {
        acknowledgeRejectedRows: activeBatch.rejectedRows === 0 ? true : acknowledgeRejected,
        duplicateResolutions: resolutions,
      });
      setCommitResult(committed);
      setActiveBatch((prev) =>
        prev ? { ...prev, status: 'COMMITTED', committedAt: committed.committedAt } : null,
      );
      await onImportCommitted();
    } catch (err) {
      setErrorText(
        err instanceof FinMindApiError ? err.problem.detail : 'Failed to commit staged CSV import.',
      );
    } finally {
      setBusyStep(null);
    }
  };

  const resetWizard = () => {
    setSelectedFile(null);
    setActiveBatch(null);
    setPreview(null);
    setCommitResult(null);
    setErrorText(null);
    setAcknowledgeRejected(false);
    setDuplicateChoices({});
  };

  return (
    <article className="fm-card" aria-labelledby="csv-import-heading">
      <div className="fm-row-title" style={{ justifyContent: 'space-between' }}>
        <div>
          <p className="fm-eyebrow">Two-Step Statement Pipeline (BR-07 · BR-08)</p>
          <h2 id="csv-import-heading" style={{ margin: '4px 0 6px', fontSize: '1.15rem' }}>
            CSV Transaction Import &amp; Preview
          </h2>
        </div>
        {activeBatch && (
          <button type="button" className="fm-btn fm-btn-secondary" onClick={resetWizard}>
            Start new CSV upload
          </button>
        )}
      </div>

      <p style={{ marginTop: 0, color: 'var(--fm-text-muted)', fontSize: '0.9rem' }}>
        Uploaded CSV files are staged in isolation for column mapping, row-level validation, and
        duplicate detection. Zero rows touch your ledger until you explicitly confirm commit.
      </p>

      {errorText && (
        <div role="alert" className="fm-state-box fm-state-error" style={{ marginBottom: 14 }}>
          {errorText}
        </div>
      )}

      {commitResult && (
        <div
          role="status"
          className="fm-state-box fm-state-partial"
          style={{ marginBottom: 14, borderColor: '#0f766e', backgroundColor: '#f0fdfa' }}
        >
          <strong>CSV import committed:</strong> {commitResult.committedCount} transaction(s) added
          to your ledger, {commitResult.skippedDuplicateCount} duplicate(s) skipped,{' '}
          {commitResult.rejectedCount} invalid row(s) excluded.
        </div>
      )}

      {/* Step 1: File Upload */}
      {!activeBatch && (
        <form onSubmit={handleUpload} className="fm-stack-sm">
          <div className="fm-field">
            <label htmlFor="csv-file-input">Select UTF-8 CSV statement (.csv, max 10 MB)</label>
            <input
              id="csv-file-input"
              type="file"
              accept=".csv,text/csv"
              onChange={(e) => setSelectedFile(e.target.files?.[0] ?? null)}
            />
          </div>
          <div>
            <button type="submit" className="fm-btn" disabled={busyStep === 'upload'}>
              {busyStep === 'upload' ? 'Uploading & inspecting...' : 'Upload CSV for staging'}
            </button>
          </div>
        </form>
      )}

      {/* Step 2: Column Mapping */}
      {activeBatch && activeBatch.status !== 'COMMITTED' && (
        <form
          onSubmit={handleMapAndPreview}
          className="fm-stack-sm"
          style={{ marginTop: 12, paddingTop: 12, borderTop: '1px solid var(--fm-border)' }}
        >
          <div className="fm-row-title">
            <strong>Staged File:</strong> <span>{activeBatch.originalFilename}</span>
            <span className="fm-badge fm-badge-teal">{activeBatch.status}</span>
            <span className="fm-badge">{activeBatch.totalRows} rows detected</span>
          </div>

          <div
            style={{
              display: 'grid',
              gridTemplateColumns: 'repeat(auto-fit, minmax(190px, 1fr))',
              gap: 12,
            }}
          >
            <div className="fm-field">
              <label htmlFor="map-date-col">Date column *</label>
              <select
                id="map-date-col"
                value={dateColumn}
                onChange={(e) => setDateColumn(e.target.value)}
                required
              >
                <option value="">-- Select header --</option>
                {activeBatch.detectedHeaders.map((h) => (
                  <option key={h} value={h}>
                    {h}
                  </option>
                ))}
              </select>
            </div>

            <div className="fm-field">
              <label htmlFor="map-amount-col">Amount column *</label>
              <select
                id="map-amount-col"
                value={amountColumn}
                onChange={(e) => setAmountColumn(e.target.value)}
                required
              >
                <option value="">-- Select header --</option>
                {activeBatch.detectedHeaders.map((h) => (
                  <option key={h} value={h}>
                    {h}
                  </option>
                ))}
              </select>
            </div>

            <div className="fm-field">
              <label htmlFor="map-type-col">Transaction type column</label>
              <select
                id="map-type-col"
                value={txTypeColumn}
                onChange={(e) => setTxTypeColumn(e.target.value)}
              >
                <option value="">(Default to EXPENSE)</option>
                {activeBatch.detectedHeaders.map((h) => (
                  <option key={h} value={h}>
                    {h}
                  </option>
                ))}
              </select>
            </div>

            <div className="fm-field">
              <label htmlFor="map-cat-col">Category column</label>
              <select
                id="map-cat-col"
                value={categoryColumn}
                onChange={(e) => setCategoryColumn(e.target.value)}
              >
                <option value="">(Auto-fallback by type)</option>
                {activeBatch.detectedHeaders.map((h) => (
                  <option key={h} value={h}>
                    {h}
                  </option>
                ))}
              </select>
            </div>

            <div className="fm-field">
              <label htmlFor="map-merchant-col">Merchant / payee column</label>
              <select
                id="map-merchant-col"
                value={merchantColumn}
                onChange={(e) => setMerchantColumn(e.target.value)}
              >
                <option value="">(None)</option>
                {activeBatch.detectedHeaders.map((h) => (
                  <option key={h} value={h}>
                    {h}
                  </option>
                ))}
              </select>
            </div>

            <div className="fm-field">
              <label htmlFor="map-note-col">Note / narration column</label>
              <select
                id="map-note-col"
                value={noteColumn}
                onChange={(e) => setNoteColumn(e.target.value)}
              >
                <option value="">(None)</option>
                {activeBatch.detectedHeaders.map((h) => (
                  <option key={h} value={h}>
                    {h}
                  </option>
                ))}
              </select>
            </div>

            <div className="fm-field">
              <label htmlFor="map-curr-col">Currency column</label>
              <select
                id="map-curr-col"
                value={currencyColumn}
                onChange={(e) => setCurrencyColumn(e.target.value)}
              >
                <option value="">(Use default currency)</option>
                {activeBatch.detectedHeaders.map((h) => (
                  <option key={h} value={h}>
                    {h}
                  </option>
                ))}
              </select>
            </div>

            <div className="fm-field">
              <label htmlFor="map-locale">Date &amp; number locale</label>
              <select
                id="map-locale"
                value={localeUsed}
                onChange={(e) => setLocaleUsed(e.target.value as 'en-IN' | 'en-US')}
              >
                <option value="en-IN">India (DD/MM/YYYY, ₹1,25,000)</option>
                <option value="en-US">US (MM/DD/YYYY, $125,000)</option>
              </select>
            </div>

            <div className="fm-field">
              <label htmlFor="map-default-currency">Default currency</label>
              <select
                id="map-default-currency"
                value={defaultCurrency}
                onChange={(e) => setDefaultCurrency(e.target.value)}
              >
                <option value="INR">INR</option>
                <option value="USD">USD</option>
                <option value="EUR">EUR</option>
                <option value="GBP">GBP</option>
              </select>
            </div>
          </div>

          <div>
            <button type="submit" className="fm-btn" disabled={busyStep === 'map'}>
              {busyStep === 'map' ? 'Validating & staging rows...' : 'Validate & preview rows'}
            </button>
          </div>
        </form>
      )}

      {/* Step 3: Staged Preview & Explicit Confirmation */}
      {preview && activeBatch && (
        <div
          className="fm-stack-sm"
          style={{ marginTop: 16, paddingTop: 16, borderTop: '1px solid var(--fm-border)' }}
        >
          <div className="fm-row-title" style={{ justifyContent: 'space-between' }}>
            <div className="fm-row-title">
              <span className="fm-badge fm-badge-teal">
                Accepted: {preview.batchSummary.acceptedRows}
              </span>
              <span className="fm-badge fm-badge-amber">
                Duplicates: {preview.batchSummary.duplicateRows}
              </span>
              <span className="fm-badge">Rejected: {preview.batchSummary.rejectedRows}</span>
            </div>
            {preview.batchSummary.rejectedRows > 0 && (
              <button
                type="button"
                className="fm-btn fm-btn-secondary"
                onClick={() => void handleDownloadRejections()}
                disabled={busyStep === 'rejections'}
              >
                Download rejections CSV
              </button>
            )}
          </div>

          <p style={{ margin: 0, fontSize: '0.82rem', color: 'var(--fm-text-muted)' }}>
            {preview.duplicateRuleSummary}
          </p>

          <div className="fm-row-title" role="group" aria-label="Filter staged preview rows">
            {(['ALL', 'ACCEPTED', 'DUPLICATE_CANDIDATE', 'REJECTED'] as const).map((tab) => (
              <button
                key={tab}
                type="button"
                className={statusFilter === tab ? 'fm-btn' : 'fm-btn fm-btn-secondary'}
                onClick={() => void handleFilterPreview(tab)}
              >
                {tab === 'ALL'
                  ? 'All rows'
                  : tab === 'DUPLICATE_CANDIDATE'
                    ? 'Duplicates'
                    : tab.charAt(0) + tab.slice(1).toLowerCase()}
              </button>
            ))}
          </div>

          <div className="fm-table-wrap">
            <table className="fm-table" aria-label="Staged CSV preview rows">
              <thead>
                <tr>
                  <th>Row #</th>
                  <th>Status</th>
                  <th>Date</th>
                  <th>Type</th>
                  <th>Amount</th>
                  <th>Category</th>
                  <th>Merchant</th>
                  <th>Validation / Duplicate Action</th>
                </tr>
              </thead>
              <tbody>
                {preview.items.map((row) => (
                  <tr key={row.stagedRowId}>
                    <td>{row.rowNumber}</td>
                    <td>
                      <span
                        className={
                          row.rowStatus === 'ACCEPTED'
                            ? 'fm-badge fm-badge-teal'
                            : row.rowStatus === 'DUPLICATE_CANDIDATE'
                              ? 'fm-badge fm-badge-amber'
                              : 'fm-badge'
                        }
                      >
                        {row.rowStatus}
                      </span>
                    </td>
                    <td>{row.parsedDate ?? '—'}</td>
                    <td>{row.parsedTxType ?? '—'}</td>
                    <td>
                      {row.parsedAmount ? `${row.parsedCurrency ?? ''} ${row.parsedAmount}` : '—'}
                    </td>
                    <td>{row.parsedCategoryName ?? '—'}</td>
                    <td>{row.parsedMerchant ?? '—'}</td>
                    <td>
                      {row.rowStatus === 'REJECTED' && (
                        <ul style={{ margin: 0, paddingLeft: 16, color: 'var(--fm-error-text)' }}>
                          {row.validationErrors.map((ve, i) => (
                            <li key={`${ve.fieldName}-${i}`}>
                              <strong>{ve.fieldName}:</strong> {ve.errorMessage}
                            </li>
                          ))}
                        </ul>
                      )}
                      {row.rowStatus === 'DUPLICATE_CANDIDATE' &&
                        activeBatch.status !== 'COMMITTED' && (
                          <label style={{ fontSize: '0.84rem' }}>
                            <span className="fm-sr-only">
                              Duplicate action for row {row.rowNumber}
                            </span>
                            <select
                              aria-label={`Duplicate resolution for row ${row.rowNumber}`}
                              value={duplicateChoices[row.stagedRowId] ?? 'SKIP_DUPLICATE'}
                              onChange={(e) =>
                                setDuplicateChoices((prev) => ({
                                  ...prev,
                                  [row.stagedRowId]: e.target.value as DuplicateResolutionAction,
                                }))
                              }
                            >
                              <option value="SKIP_DUPLICATE">Skip duplicate</option>
                              <option value="KEEP_BOTH">Keep both</option>
                            </select>
                          </label>
                        )}
                      {row.rowStatus === 'ACCEPTED' && <span>Ready to commit</span>}
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>

          {activeBatch.status === 'PREVIEW_READY' && (
            <div className="fm-row-card" style={{ marginTop: 8 }}>
              <div className="fm-stack-sm">
                {preview.batchSummary.rejectedRows > 0 && (
                  <label className="fm-checkbox-row" style={{ marginBottom: 0 }}>
                    <input
                      type="checkbox"
                      checked={acknowledgeRejected}
                      onChange={(e) => setAcknowledgeRejected(e.target.checked)}
                    />
                    <span>
                      I acknowledge that {preview.batchSummary.rejectedRows} rejected row(s) contain
                      validation errors and will be excluded from commit (OQ-30).
                    </span>
                  </label>
                )}
                <span style={{ fontSize: '0.86rem', color: 'var(--fm-text-muted)' }}>
                  Confirming commit writes valid staged rows and any &ldquo;Keep both&rdquo; rows
                  atomically to your ledger.
                </span>
              </div>
              <button
                type="button"
                className="fm-btn"
                disabled={
                  busyStep === 'commit' ||
                  (preview.batchSummary.rejectedRows > 0 && !acknowledgeRejected)
                }
                onClick={() => void handleExplicitCommit()}
              >
                {busyStep === 'commit' ? 'Committing to ledger...' : 'Confirm & commit import'}
              </button>
            </div>
          )}
        </div>
      )}

      {/* Recent Import Batch History */}
      {recentBatches.length > 0 && (
        <div style={{ marginTop: 18, paddingTop: 14, borderTop: '1px solid var(--fm-border)' }}>
          <h3 style={{ margin: '0 0 8px', fontSize: '0.98rem' }}>Recent CSV Import Batches</h3>
          <div className="fm-table-wrap">
            <table className="fm-table" aria-label="Recent CSV import batches">
              <thead>
                <tr>
                  <th>Filename</th>
                  <th>Status</th>
                  <th>Total</th>
                  <th>Accepted</th>
                  <th>Duplicates</th>
                  <th>Rejected</th>
                </tr>
              </thead>
              <tbody>
                {recentBatches.map((b) => (
                  <tr key={b.importId}>
                    <td>{b.originalFilename}</td>
                    <td>
                      <span className="fm-badge">{b.status}</span>
                    </td>
                    <td>{b.totalRows}</td>
                    <td>{b.acceptedRows}</td>
                    <td>{b.duplicateRows}</td>
                    <td>{b.rejectedRows}</td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        </div>
      )}
    </article>
  );
};
