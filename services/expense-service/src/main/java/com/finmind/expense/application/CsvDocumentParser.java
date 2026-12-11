package com.finmind.expense.application;

import com.finmind.expense.domain.ExpenseApiErrors;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

/**
 * Strict UTF-8 CSV reader tailored for FinMind bank/expense statements (EXP-04, A-IMP-01).
 * Rejects invalid UTF-8 byte sequences, unclosed quotes, empty headers, duplicate headers, and row-limit overflows.
 */
@Component
public class CsvDocumentParser {

    public record ParsedCsvDocument(List<String> headers, List<Map<String, String>> rows) {}

    public String decodeStrictUtf8(byte[] rawBytes) {
        if (rawBytes == null || rawBytes.length == 0) {
            throw ExpenseApiErrors.of(
                    HttpStatus.BAD_REQUEST, "INVALID_IMPORT_FILE", "Uploaded CSV file is empty.");
        }
        try {
            String text = StandardCharsets.UTF_8
                    .newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(rawBytes))
                    .toString();
            if (text.startsWith("\uFEFF")) {
                text = text.substring(1);
            }
            return text;
        } catch (CharacterCodingException ex) {
            throw ExpenseApiErrors.of(
                    HttpStatus.BAD_REQUEST, "INVALID_IMPORT_FILE", "CSV file must be valid UTF-8 encoded text.");
        }
    }

    public ParsedCsvDocument parseText(String content, int maxDataRows) {
        if (content == null || content.isBlank()) {
            throw ExpenseApiErrors.of(
                    HttpStatus.BAD_REQUEST, "INVALID_IMPORT_FILE", "CSV file has no header or data rows.");
        }
        List<List<String>> table = tokenizeRecords(content, maxDataRows + 1);
        if (table.isEmpty()) {
            throw ExpenseApiErrors.of(
                    HttpStatus.BAD_REQUEST, "INVALID_IMPORT_FILE", "CSV file has no header row.");
        }
        List<String> headerCells = table.get(0);
        List<String> headers = new ArrayList<>(headerCells.size());
        Set<String> seen = new LinkedHashSet<>();
        for (int idx = 0; idx < headerCells.size(); idx++) {
            String name = headerCells.get(idx).trim();
            if (name.isEmpty()) {
                throw ExpenseApiErrors.of(
                        HttpStatus.BAD_REQUEST,
                        "INVALID_IMPORT_FILE",
                        "CSV header column " + (idx + 1) + " is blank.");
            }
            if (!seen.add(name.toLowerCase())) {
                throw ExpenseApiErrors.of(
                        HttpStatus.BAD_REQUEST,
                        "INVALID_IMPORT_FILE",
                        "CSV contains duplicate header name: " + name);
            }
            headers.add(name);
        }

        List<Map<String, String>> dataRows = new ArrayList<>();
        for (int r = 1; r < table.size(); r++) {
            List<String> cells = table.get(r);
            boolean allBlank = cells.stream().allMatch(c -> c == null || c.trim().isEmpty());
            if (allBlank) {
                continue;
            }
            if (dataRows.size() >= maxDataRows) {
                throw ExpenseApiErrors.of(
                        HttpStatus.PAYLOAD_TOO_LARGE,
                        "PAYLOAD_TOO_LARGE",
                        "CSV exceeds maximum allowed row count of " + maxDataRows + ".");
            }
            Map<String, String> rowMap = new LinkedHashMap<>();
            for (int c = 0; c < headers.size(); c++) {
                String val = c < cells.size() ? cells.get(c) : "";
                rowMap.put(headers.get(c), val == null ? "" : val.trim());
            }
            dataRows.add(rowMap);
        }

        if (dataRows.isEmpty()) {
            throw ExpenseApiErrors.of(
                    HttpStatus.BAD_REQUEST, "INVALID_IMPORT_FILE", "CSV file contains headers but zero data rows.");
        }
        return new ParsedCsvDocument(headers, dataRows);
    }

    private List<List<String>> tokenizeRecords(String text, int maxRecords) {
        List<List<String>> records = new ArrayList<>();
        List<String> currentRow = new ArrayList<>();
        StringBuilder cell = new StringBuilder();
        boolean insideQuotes = false;
        int len = text.length();

        for (int i = 0; i < len; i++) {
            char ch = text.charAt(i);
            if (insideQuotes) {
                if (ch == '"') {
                    if (i + 1 < len && text.charAt(i + 1) == '"') {
                        cell.append('"');
                        i++;
                    } else {
                        insideQuotes = false;
                    }
                } else {
                    cell.append(ch);
                }
            } else {
                if (ch == '"') {
                    if (cell.length() > 0) {
                        throw ExpenseApiErrors.of(
                                HttpStatus.BAD_REQUEST,
                                "INVALID_IMPORT_FILE",
                                "Malformed CSV: unexpected quote inside unquoted field.");
                    }
                    insideQuotes = true;
                } else if (ch == ',') {
                    currentRow.add(cell.toString());
                    cell.setLength(0);
                } else if (ch == '\r' || ch == '\n') {
                    if (ch == '\r' && i + 1 < len && text.charAt(i + 1) == '\n') {
                        i++;
                    }
                    currentRow.add(cell.toString());
                    cell.setLength(0);
                    if (!(currentRow.size() == 1 && currentRow.get(0).isEmpty())) {
                        records.add(currentRow);
                        if (records.size() > maxRecords) {
                            throw ExpenseApiErrors.of(
                                    HttpStatus.PAYLOAD_TOO_LARGE,
                                    "PAYLOAD_TOO_LARGE",
                                    "CSV exceeds maximum allowed row count of " + (maxRecords - 1) + ".");
                        }
                    }
                    currentRow = new ArrayList<>();
                } else {
                    cell.append(ch);
                }
            }
        }

        if (insideQuotes) {
            throw ExpenseApiErrors.of(
                    HttpStatus.BAD_REQUEST, "INVALID_IMPORT_FILE", "Malformed CSV: unclosed quoted field.");
        }
        if (cell.length() > 0 || !currentRow.isEmpty()) {
            currentRow.add(cell.toString());
            records.add(currentRow);
        }
        return records;
    }
}
