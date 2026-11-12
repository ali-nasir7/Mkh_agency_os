/** Same rule as the server (SettingsApi.DOCUMENT_NUMBER): 1-20 of letters, digits, - / _ . starting with a letter or digit. */
export const DOCUMENT_NUMBER = /^[A-Za-z0-9][A-Za-z0-9/_.-]{0,19}$/;
