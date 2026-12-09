import firebaseRulesPlugin from '@firebase/eslint-plugin-security-rules';

export default [
  {
    ignores: [
      'dist/**/*',
      'node_modules/**/*',
      'android-project/**/*',
      'src/**/*',
      'public/**/*',
      'server.ts',
      'vite.config.ts',
      '*.ts',
      '*.tsx',
      '*.js',
    ],
  },
  firebaseRulesPlugin.configs['flat/recommended'],
];
