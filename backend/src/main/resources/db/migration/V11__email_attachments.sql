-- Invoices, quotations and credit notes are emailed with their generated PDF attached (the templates say "attached").
-- The file itself stays in uploaded_file; the delivery only points at it.
ALTER TABLE email_delivery ADD COLUMN attachment_file_id uuid REFERENCES uploaded_file(id);
