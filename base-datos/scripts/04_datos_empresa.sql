-- =====================================================================
-- CaptaBot – Equipo ERROR 404
-- Script 04: datos de la empresa interesada (empresa, rubro y correo)
-- Se puede volver a ejecutar sobre una base existente; no borra datos.
-- =====================================================================

ALTER TABLE prospectos ADD COLUMN IF NOT EXISTS empresa VARCHAR(120);
ALTER TABLE prospectos ADD COLUMN IF NOT EXISTS rubro   VARCHAR(80);
ALTER TABLE prospectos ADD COLUMN IF NOT EXISTS correo  VARCHAR(150);
