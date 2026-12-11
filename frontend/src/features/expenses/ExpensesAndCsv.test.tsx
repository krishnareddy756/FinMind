import { render, screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { beforeEach, describe, expect, it, vi } from 'vitest';
import { ExpensesWorkspacePage } from './ExpensesWorkspacePage';
import { expenseApi, type CategoryDto, type TransactionDto } from './expenseApi';

vi.mock('./expenseApi', () => ({
  expenseApi: {
    listCategories: vi.fn(),
    createCategory: vi.fn(),
    listTransactions: vi.fn(),
    getTransaction: vi.fn(),
    createTransaction: vi.fn(),
    updateTransaction: vi.fn(),
    deleteTransaction: vi.fn(),
    exportTransactionsCsv: vi.fn(),
    uploadImportCsv: vi.fn(),
    listImportBatches: vi.fn(),
    configureImportMapping: vi.fn(),
    getImportPreview: vi.fn(),
    commitImportBatch: vi.fn(),
    downloadImportRejectionsCsv: vi.fn(),
  },
}));

const SEEDED_CATEGORIES: CategoryDto[] = [
  {
    id: '00000000-0000-4000-8000-000000000102',
    name: 'Food',
    categoryType: 'EXPENSE',
    isSystem: true,
    isActive: true,
    version: 0,
  },
  {
    id: '00000000-0000-4000-8000-000000000401',
    name: 'SIP / Investment',
    categoryType: 'INVESTMENT',
    isSystem: true,
    isActive: true,
    version: 0,
  },
];

describe('ExpensesWorkspacePage & CsvImportSection (M4)', () => {
  beforeEach(() => {
    vi.clearAllMocks();
    vi.mocked(expenseApi.listCategories).mockResolvedValue({ items: SEEDED_CATEGORIES });
    vi.mocked(expenseApi.listImportBatches).mockResolvedValue({
      items: [],
      page: { limit: 8, returnedCount: 0, nextCursor: null, hasMore: false },
    });
  });

  it('creates, inspects, edits, and deletes manual transactions with confirmation dialog', async () => {
    const user = userEvent.setup({ delay: null });
    const initialTx: TransactionDto = {
      id: 'tx-101',
      txType: 'EXPENSE',
      amount: '450.0000',
      currency: 'INR',
      transactionDate: '2026-11-10',
      categoryId: '00000000-0000-4000-8000-000000000102',
      categoryName: 'Food',
      merchant: 'Blue Tokai Coffee',
      note: 'Morning coffee',
      sourceType: 'MANUAL',
      importBatchId: null,
      relatedTransactionId: null,
      investmentSymbolRef: null,
      version: 0,
      createdAt: '2026-11-10T08:00:00Z',
      updatedAt: '2026-11-10T08:00:00Z',
    };

    vi.mocked(expenseApi.listTransactions)
      .mockResolvedValueOnce({
        items: [],
        page: { limit: 15, returnedCount: 0, nextCursor: null, hasMore: false },
      })
      .mockResolvedValueOnce({
        items: [initialTx],
        page: { limit: 15, returnedCount: 1, nextCursor: null, hasMore: false },
      })
      .mockResolvedValueOnce({
        items: [{ ...initialTx, note: 'Updated coffee note', version: 1 }],
        page: { limit: 15, returnedCount: 1, nextCursor: null, hasMore: false },
      })
      .mockResolvedValueOnce({
        items: [],
        page: { limit: 15, returnedCount: 0, nextCursor: null, hasMore: false },
      });

    vi.mocked(expenseApi.createTransaction).mockResolvedValue(initialTx);
    vi.mocked(expenseApi.updateTransaction).mockResolvedValue({
      ...initialTx,
      note: 'Updated coffee note',
      version: 1,
    });
    vi.mocked(expenseApi.deleteTransaction).mockResolvedValue(undefined);

    render(<ExpensesWorkspacePage />);

    await waitFor(() =>
      expect(screen.getByText(/No transactions match the current filters/i)).toBeInTheDocument(),
    );

    // Create manual transaction
    await user.type(screen.getByLabelText(/Amount \(positive decimal\)/i), '450.00');
    await user.clear(screen.getByLabelText(/Transaction date/i));
    await user.type(screen.getByLabelText(/Transaction date/i), '2026-11-10');
    await user.type(screen.getByLabelText(/Merchant \/ counterparty/i), 'Blue Tokai Coffee');
    await user.type(screen.getByLabelText(/^Note$/i), 'Morning coffee');
    await user.click(screen.getByRole('button', { name: 'Add transaction' }));

    await waitFor(() => expect(screen.getByText('Blue Tokai Coffee')).toBeInTheDocument());
    expect(expenseApi.createTransaction).toHaveBeenCalledWith(
      expect.objectContaining({
        txType: 'EXPENSE',
        amount: '450.00',
        merchant: 'Blue Tokai Coffee',
      }),
    );

    // Inspect details
    await user.click(screen.getByRole('button', { name: /View transaction Blue Tokai Coffee/i }));
    expect(
      screen.getByRole('region', { name: /Selected transaction details/i }),
    ).toBeInTheDocument();

    // Edit transaction
    await user.click(screen.getByRole('button', { name: /Edit transaction Blue Tokai Coffee/i }));
    const noteInput = screen.getByLabelText(/^Note$/i);
    await user.clear(noteInput);
    await user.type(noteInput, 'Updated coffee note');
    await user.click(screen.getByRole('button', { name: 'Save transaction changes' }));

    await waitFor(() =>
      expect(expenseApi.updateTransaction).toHaveBeenCalledWith(
        'tx-101',
        expect.objectContaining({ note: 'Updated coffee note', expectedVersion: 0 }),
      ),
    );

    // Delete with confirmation dialog
    await user.click(screen.getByRole('button', { name: /Delete transaction Blue Tokai Coffee/i }));
    expect(screen.getByRole('dialog')).toBeInTheDocument();
    await user.click(screen.getByRole('button', { name: 'Confirm delete' }));

    await waitFor(() => expect(expenseApi.deleteTransaction).toHaveBeenCalledWith('tx-101'));
  }, 15000);

  it('stages CSV upload, previews valid/duplicate/rejected rows, enforces rejection acknowledgement, and commits explicitly', async () => {
    const user = userEvent.setup({ delay: null });
    vi.mocked(expenseApi.listTransactions).mockResolvedValue({
      items: [],
      page: { limit: 15, returnedCount: 0, nextCursor: null, hasMore: false },
    });

    vi.mocked(expenseApi.uploadImportCsv).mockResolvedValue({
      importId: 'imp-201',
      fileFormat: 'CSV',
      originalFilename: 'november.csv',
      fileSizeBytes: 256,
      sheetName: null,
      detectedSheets: [],
      detectedHeaders: ['Date', 'Amount', 'Type', 'Merchant'],
      status: 'UPLOADED',
      totalRows: 3,
      acceptedRows: 0,
      rejectedRows: 0,
      duplicateRows: 0,
      version: 0,
      createdAt: '2026-11-15T10:00:00Z',
      committedAt: null,
    });

    vi.mocked(expenseApi.configureImportMapping).mockResolvedValue({
      importId: 'imp-201',
      fileFormat: 'CSV',
      originalFilename: 'november.csv',
      fileSizeBytes: 256,
      sheetName: null,
      detectedSheets: [],
      detectedHeaders: ['Date', 'Amount', 'Type', 'Merchant'],
      status: 'PREVIEW_READY',
      totalRows: 3,
      acceptedRows: 1,
      rejectedRows: 1,
      duplicateRows: 1,
      version: 1,
      createdAt: '2026-11-15T10:00:00Z',
      committedAt: null,
    });

    vi.mocked(expenseApi.getImportPreview).mockResolvedValue({
      batchSummary: {
        importId: 'imp-201',
        fileFormat: 'CSV',
        originalFilename: 'november.csv',
        fileSizeBytes: 256,
        sheetName: null,
        detectedSheets: [],
        detectedHeaders: ['Date', 'Amount', 'Type', 'Merchant'],
        status: 'PREVIEW_READY',
        totalRows: 3,
        acceptedRows: 1,
        rejectedRows: 1,
        duplicateRows: 1,
        version: 1,
        createdAt: '2026-11-15T10:00:00Z',
        committedAt: null,
      },
      duplicateRuleSummary: 'Platform duplicate rule: exact date, amount, currency, merchant.',
      items: [
        {
          stagedRowId: 'row-1',
          rowNumber: 1,
          rowStatus: 'ACCEPTED',
          parsedTxType: 'EXPENSE',
          parsedAmount: '1200.0000',
          parsedCurrency: 'INR',
          parsedDate: '2026-11-12',
          parsedCategoryName: 'Food',
          parsedMerchant: 'BigBasket',
          duplicateOfTxId: null,
          validationErrors: [],
        },
        {
          stagedRowId: 'row-2',
          rowNumber: 2,
          rowStatus: 'DUPLICATE_CANDIDATE',
          parsedTxType: 'EXPENSE',
          parsedAmount: '450.0000',
          parsedCurrency: 'INR',
          parsedDate: '2026-11-10',
          parsedCategoryName: 'Food',
          parsedMerchant: 'Blue Tokai Coffee',
          duplicateOfTxId: 'tx-existing',
          validationErrors: [],
        },
        {
          stagedRowId: 'row-3',
          rowNumber: 3,
          rowStatus: 'REJECTED',
          parsedTxType: null,
          parsedAmount: null,
          parsedCurrency: 'INR',
          parsedDate: null,
          parsedCategoryName: null,
          parsedMerchant: 'Bad Row',
          duplicateOfTxId: null,
          validationErrors: [
            {
              rowNumber: 3,
              fieldName: 'date',
              errorCode: 'INVALID_DATE',
              errorMessage: 'Unrecognized date value.',
            },
          ],
        },
      ],
      page: { page: 0, size: 100, totalElements: 3, totalPages: 1 },
    });

    vi.mocked(expenseApi.commitImportBatch).mockResolvedValue({
      importId: 'imp-201',
      status: 'COMMITTED',
      committedCount: 1,
      skippedDuplicateCount: 1,
      rejectedCount: 1,
      committedAt: '2026-11-15T10:01:00Z',
      rejectionsReportUrl: '/api/v1/imports/imp-201/rejections?format=CSV',
    });

    render(<ExpensesWorkspacePage />);
    await waitFor(() =>
      expect(screen.getByLabelText(/Select UTF-8 CSV statement/i)).toBeInTheDocument(),
    );

    const csvFile = new File(
      ['Date,Amount,Type,Merchant\n2026-11-12,1200,EXPENSE,BigBasket'],
      'november.csv',
      {
        type: 'text/csv',
      },
    );
    await user.upload(screen.getByLabelText(/Select UTF-8 CSV statement/i), csvFile);
    await user.click(screen.getByRole('button', { name: 'Upload CSV for staging' }));

    await waitFor(() =>
      expect(screen.getByRole('button', { name: 'Validate & preview rows' })).toBeInTheDocument(),
    );

    await user.click(screen.getByRole('button', { name: 'Validate & preview rows' }));

    await waitFor(() => expect(screen.getByText('Unrecognized date value.')).toBeInTheDocument());
    expect(screen.getByText('ACCEPTED')).toBeInTheDocument();
    expect(screen.getByText('DUPLICATE_CANDIDATE')).toBeInTheDocument();
    expect(screen.getByText('REJECTED')).toBeInTheDocument();

    // Commit button disabled until rejected rows are explicitly acknowledged
    const commitBtn = screen.getByRole('button', { name: 'Confirm & commit import' });
    expect(commitBtn).toBeDisabled();

    await user.click(screen.getByRole('checkbox', { name: /I acknowledge that 1 rejected row/i }));
    expect(commitBtn).toBeEnabled();

    await user.click(commitBtn);

    await waitFor(() =>
      expect(expenseApi.commitImportBatch).toHaveBeenCalledWith(
        'imp-201',
        expect.objectContaining({
          acknowledgeRejectedRows: true,
          duplicateResolutions: [{ stagedRowId: 'row-2', action: 'SKIP_DUPLICATE' }],
        }),
      ),
    );
    expect(screen.getByText(/CSV import committed:/i)).toBeInTheDocument();
  }, 15000);
});
