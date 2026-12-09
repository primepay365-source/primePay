package com.primepay.common.web;

import com.lowagie.text.Chunk;
import com.lowagie.text.Document;
import com.lowagie.text.DocumentException;
import com.lowagie.text.Font;
import com.lowagie.text.FontFactory;
import com.lowagie.text.PageSize;
import com.lowagie.text.Paragraph;
import com.lowagie.text.Phrase;
import com.lowagie.text.pdf.PdfPCell;
import com.lowagie.text.pdf.PdfPTable;
import com.lowagie.text.pdf.PdfWriter;
import java.awt.Color;
import java.io.ByteArrayOutputStream;
import java.util.List;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;

/**
 * Small PDF builder for statements and receipts, in the style of {@link CsvWriter}: construct with a title, add
 * meta lines / a table / a note, then {@code download(fileName)}. Backed by OpenPDF.
 */
public class PdfReport {
    private static final Color HEADER_BG = new Color(31, 41, 92);
    private final Document document = new Document(PageSize.A4, 40, 40, 48, 40);
    private final ByteArrayOutputStream out = new ByteArrayOutputStream();

    public PdfReport(String title) {
        try {
            PdfWriter.getInstance(document, out);
            document.open();
            Paragraph heading = new Paragraph("PrimePay", FontFactory.getFont(FontFactory.HELVETICA_BOLD, 18, new Color(79, 70, 229)));
            document.add(heading);
            document.add(new Paragraph(title, FontFactory.getFont(FontFactory.HELVETICA_BOLD, 14)));
        } catch (DocumentException e) {
            throw new IllegalStateException("Could not start PDF", e);
        }
    }

    public PdfReport meta(String... lines) {
        Font font = FontFactory.getFont(FontFactory.HELVETICA, 9, Color.GRAY);
        for (String line : lines) {
            if (line != null && !line.isBlank()) {
                document.add(new Paragraph(line, font));
            }
        }
        document.add(Chunk.NEWLINE);
        return this;
    }

    public PdfReport table(String[] headers, List<String[]> rows) {
        PdfPTable table = new PdfPTable(headers.length);
        table.setWidthPercentage(100);
        Font headFont = FontFactory.getFont(FontFactory.HELVETICA_BOLD, 9, Color.WHITE);
        for (String header : headers) {
            PdfPCell cell = new PdfPCell(new Phrase(header, headFont));
            cell.setBackgroundColor(HEADER_BG);
            cell.setPadding(5);
            table.addCell(cell);
        }
        Font cellFont = FontFactory.getFont(FontFactory.HELVETICA, 9);
        boolean shade = false;
        for (String[] row : rows) {
            for (String value : row) {
                PdfPCell cell = new PdfPCell(new Phrase(value == null ? "" : value, cellFont));
                cell.setPadding(4);
                if (shade) {
                    cell.setBackgroundColor(new Color(245, 247, 251));
                }
                table.addCell(cell);
            }
            shade = !shade;
        }
        document.add(table);
        return this;
    }

    public PdfReport note(String text) {
        document.add(Chunk.NEWLINE);
        document.add(new Paragraph(text, FontFactory.getFont(FontFactory.HELVETICA_OBLIQUE, 8, Color.GRAY)));
        return this;
    }

    public ResponseEntity<byte[]> download(String fileName) {
        document.close();
        byte[] bytes = out.toByteArray();
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_PDF);
        headers.setContentDisposition(ContentDisposition.attachment().filename(fileName).build());
        return ResponseEntity.ok().headers(headers).body(bytes);
    }
}
