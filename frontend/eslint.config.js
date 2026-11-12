import js from '@eslint/js';
import globals from 'globals';
import reactHooks from 'eslint-plugin-react-hooks';
import tseslint from 'typescript-eslint';

export default tseslint.config(
  { ignores: ['dist', 'coverage'] },
  {
    extends: [js.configs.recommended, ...tseslint.configs.recommended],
    files: ['**/*.{ts,tsx}'],
    languageOptions: { ecmaVersion: 2022, globals: globals.browser },
    plugins: { 'react-hooks': reactHooks },
    rules: {
      ...reactHooks.configs.recommended.rules,
      'no-restricted-syntax': ['error', {
        selector: "Literal[value=/#[0-9a-fA-F]{6}\\b/]",
        message: 'Use brand tokens (bg-mkh-red, text-ink, ...) instead of raw hex colours.',
      }],
    },
  },
  {
    // The MKH Portal landing page and portal login are the owner's own design, ported verbatim (dark, with its own
    // palette in features/landing/landing.css and inline styles). The brand-token rule is for the app screens only.
    files: ['src/features/landing/**/*.{ts,tsx}'],
    rules: { 'no-restricted-syntax': 'off' },
  },
);
