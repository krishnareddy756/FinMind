import { apiRequest, apiRequestText, createCorrelationId } from '../../shared/api/httpClient';

export type TransactionType =
  'INCOME' | 'EXPENSE' | 'TRANSFER' | 'REFUND' | 'INVESTMENT_CONTRIBUTION';

export type CategoryType = 'EXPENSE' | 'INCOME' | 'TRANSFER' | 'INVESTMENT' | 'GENERAL';

export type TransactionSourceType = 'MANUAL' | 'CSV_IMPORT' | 'EXCEL_IMPORT' | 'AUTO_AGGREGATOR';

export type ImportBatchStatus =
  'UPLOADED' | 'MAPPED' | 'PREVIEW_READY' | 'COMMITTED' | 'CANCELLED' | 'FAILED';

export type StagedRowStatus = 'ACCEPTED' | 'REJECTED' | 'DUPLICATE_CANDIDATE' | 'COMMITTED';

export type DuplicateResolutionAction = 'SKIP_DUPLICATE' | 'KEEP_BOTH';

export interface CursorPageMeta {
  limit: number;
  returnedCount: number;
  nextCursor: string | null;
  hasMore: boolean;
}

export interface OffsetPageMeta {
  page: number;
  size: number;
  totalElements: number;
  totalPages: number;
}

export interface CategoryDto {
  id: string;
  name: string;
  categoryType: CategoryType;
  isSystem: boolean;
  isActive: boolean;
  version: number;
}

export interface TransactionDto {
  id: string;
  txType: TransactionType;
  amount: string;
  currency: string;
  transactionDate: string;
  categoryId: string;
  categoryName: string;
  merchant: string | null;
  note: string | null;
  sourceType: TransactionSourceType;
  importBatchId: string | null;
  relatedTransactionId: string | null;
  investmentSymbolRef: string | null;
  version: number;
  createdAt: string;
  updatedAt: string;
}

export interface CreateTransactionInput {
  txType: TransactionType;
  amount: string;
  currency?: string;
  transactionDate: string;
  categoryId: string;
  merchant?: string | null;
  note?: string | null;
  relatedTransactionId?: string | null;
  investmentSymbolRef?: string | null;
}

export interface UpdateTransactionInput extends Partial<CreateTransactionInput> {
  expectedVersion: number;
}

export interface TransactionQueryFilters {
  fromDate?: string | undefined;
  toDate?: string | undefined;
  categoryId?: string | undefined;
  txType?: TransactionType | '' | undefined;
  sourceType?: 'MANUAL' | 'CSV_IMPORT' | 'EXCEL_IMPORT' | '' | undefined;
  q?: string | undefined;
  sort?: 'transactionDate:desc' | 'transactionDate:asc' | 'amount:desc' | 'amount:asc' | undefined;
  limit?: number | undefined;
  cursor?: string | null | undefined;
}

export interface ImportBatchDto {
  importId: string;
  fileFormat: 'CSV' | 'XLSX';
  originalFilename: string;
  fileSizeBytes: number;
  sheetName: string | null;
  detectedSheets: string[];
  detectedHeaders: string[];
  sampleRows?: Array<Record<string, string>>;
  status: ImportBatchStatus;
  totalRows: number;
  acceptedRows: number;
  rejectedRows: number;
  duplicateRows: number;
  duplicateRuleSummary?: string;
  version: number;
  createdAt: string;
  committedAt: string | null;
}

export interface ColumnMappingInput {
  dateColumn: string;
  amountColumn: string;
  txTypeColumn?: string | null;
  categoryColumn?: string | null;
  merchantColumn?: string | null;
  noteColumn?: string | null;
  currencyColumn?: string | null;
}

export interface ImportMappingInput {
  localeUsed?: string;
  defaultCurrency?: string;
  dateFormat?: string | null;
  columnMapping: ColumnMappingInput;
  expectedVersion?: number;
}

export interface ImportValidationErrorDto {
  rowNumber: number;
  fieldName: string;
  errorCode: string;
  errorMessage: string;
}

export interface ImportStagedRowDto {
  stagedRowId: string;
  rowNumber: number;
  rowStatus: StagedRowStatus;
  parsedTxType: string | null;
  parsedAmount: string | null;
  parsedCurrency: string | null;
  parsedDate: string | null;
  parsedCategoryName: string | null;
  parsedMerchant: string | null;
  duplicateOfTxId: string | null;
  validationErrors: ImportValidationErrorDto[];
}

export interface ImportPreviewResponse {
  batchSummary: ImportBatchDto;
  duplicateRuleSummary: string;
  items: ImportStagedRowDto[];
  page: OffsetPageMeta;
}

export interface ImportCommitResponse {
  importId: string;
  status: ImportBatchStatus;
  committedCount: number;
  skippedDuplicateCount: number;
  rejectedCount: number;
  committedAt: string;
  rejectionsReportUrl: string | null;
}

function toQueryString(
  params: Record<string, string | number | boolean | null | undefined>,
): string {
  const sp = new URLSearchParams();
  for (const [k, v] of Object.entries(params)) {
    if (v !== undefined && v !== null && v !== '') {
      sp.set(k, String(v));
    }
  }
  const qs = sp.toString();
  return qs ? `?${qs}` : '';
}

export const expenseApi = {
  listCategories(includeInactive = false): Promise<{ items: CategoryDto[] }> {
    return apiRequest(`/api/v1/categories${toQueryString({ includeInactive })}`);
  },

  createCategory(name: string, categoryType: CategoryType): Promise<CategoryDto> {
    return apiRequest('/api/v1/categories', {
      method: 'POST',
      body: JSON.stringify({ name, categoryType }),
    });
  },

  listTransactions(
    filters: TransactionQueryFilters = {},
  ): Promise<{ items: TransactionDto[]; page: CursorPageMeta }> {
    return apiRequest(
      `/api/v1/transactions${toQueryString({
        fromDate: filters.fromDate,
        toDate: filters.toDate,
        categoryId: filters.categoryId,
        txType: filters.txType,
        sourceType: filters.sourceType,
        q: filters.q,
        sort: filters.sort ?? 'transactionDate:desc',
        limit: filters.limit ?? 20,
        cursor: filters.cursor,
      })}`,
    );
  },

  getTransaction(transactionId: string): Promise<TransactionDto> {
    return apiRequest(`/api/v1/transactions/${encodeURIComponent(transactionId)}`);
  },

  createTransaction(
    input: CreateTransactionInput,
    idempotencyKey = createCorrelationId(),
  ): Promise<TransactionDto> {
    return apiRequest('/api/v1/transactions', {
      method: 'POST',
      headers: { 'Idempotency-Key': idempotencyKey },
      body: JSON.stringify(input),
    });
  },

  updateTransaction(transactionId: string, input: UpdateTransactionInput): Promise<TransactionDto> {
    return apiRequest(`/api/v1/transactions/${encodeURIComponent(transactionId)}`, {
      method: 'PATCH',
      headers: { 'If-Match': `W/"${input.expectedVersion}"` },
      body: JSON.stringify(input),
    });
  },

  deleteTransaction(transactionId: string): Promise<void> {
    return apiRequest(`/api/v1/transactions/${encodeURIComponent(transactionId)}`, {
      method: 'DELETE',
    });
  },

  exportTransactionsCsv(
    filters: Pick<TransactionQueryFilters, 'fromDate' | 'toDate' | 'categoryId' | 'txType'> = {},
  ): Promise<string> {
    return apiRequestText(
      `/api/v1/transactions/export${toQueryString({
        format: 'CSV',
        fromDate: filters.fromDate,
        toDate: filters.toDate,
        categoryId: filters.categoryId,
        txType: filters.txType,
      })}`,
    );
  },

  uploadImportCsv(file: File): Promise<ImportBatchDto> {
    const formData = new FormData();
    formData.append('file', file);
    return apiRequest('/api/v1/imports', {
      method: 'POST',
      body: formData,
    });
  },

  listImportBatches(limit = 10): Promise<{ items: ImportBatchDto[]; page: CursorPageMeta }> {
    return apiRequest(`/api/v1/imports${toQueryString({ limit })}`);
  },

  configureImportMapping(importId: string, input: ImportMappingInput): Promise<ImportBatchDto> {
    return apiRequest(`/api/v1/imports/${encodeURIComponent(importId)}/mapping`, {
      method: 'PUT',
      body: JSON.stringify(input),
    });
  },

  getImportPreview(
    importId: string,
    rowStatus?: 'ACCEPTED' | 'REJECTED' | 'DUPLICATE_CANDIDATE',
    page = 0,
    size = 50,
  ): Promise<ImportPreviewResponse> {
    return apiRequest(
      `/api/v1/imports/${encodeURIComponent(importId)}/preview${toQueryString({
        rowStatus,
        page,
        size,
      })}`,
    );
  },

  commitImportBatch(
    importId: string,
    payload: {
      acknowledgeRejectedRows: boolean;
      duplicateResolutions: Array<{ stagedRowId: string; action: DuplicateResolutionAction }>;
      expectedVersion?: number;
    },
    idempotencyKey = createCorrelationId(),
  ): Promise<ImportCommitResponse> {
    return apiRequest(`/api/v1/imports/${encodeURIComponent(importId)}/commit`, {
      method: 'POST',
      headers: { 'Idempotency-Key': idempotencyKey },
      body: JSON.stringify(payload),
    });
  },

  downloadImportRejectionsCsv(importId: string): Promise<string> {
    return apiRequestText(`/api/v1/imports/${encodeURIComponent(importId)}/rejections?format=CSV`);
  },
};
