import { describe, expect, it } from 'vitest';
import { makeBackup } from '../test/fixtures';
import { EMPTY_BACKUP_FORM, generatePassword, toBackupForm, toBackupSettings } from './backupForm';

describe('backup form', () => {
  it('starts with a nightly backup to a storage box when nothing is saved', () => {
    const form = toBackupForm(null);

    expect(form).toBe(EMPTY_BACKUP_FORM);
    expect(toBackupSettings({ ...form, host: ' u1.your-storagebox.de ', user: 'u1', password: 'secret' })).toMatchObject({
      destination: { type: 'SFTP', host: 'u1.your-storagebox.de', port: 23, user: 'u1', path: 'smegshots', secretKey: null },
      password: 'secret',
      contents: { database: true, derivatives: true },
      schedule: { enabled: true, time: '03:00', days: [] },
      retention: { keepLast: null, keepDaily: 7, keepWeekly: 4, keepMonthly: 12, keepYearly: null, prune: true },
      check: { enabled: true, day: 'SUNDAY', readDataPercent: 2 },
      tuning: { uploadLimitKib: null, compression: 'AUTO' },
    });
  });

  it('shows saved settings without secrets and sends empty secrets as "keep"', () => {
    const saved = makeBackup({
      settings: {
        destination: {
          type: 'S3',
          host: null,
          port: null,
          user: null,
          path: 'photos',
          endpoint: 's3.example',
          bucket: 'bucket',
          region: null,
          url: null,
          repository: null,
          accessKey: 'KEYID',
          secretKey: null,
          environment: { AWS_SESSION_TOKEN: '' },
          options: ['s3.bucket-lookup=path'],
        },
      },
    }).settings;

    const form = toBackupForm(saved);

    expect(form.secretKey).toBe('');
    expect(form.password).toBe('');
    expect(form.environment).toBe('AWS_SESSION_TOKEN=');
    expect(form.options).toBe('s3.bucket-lookup=path');
    const request = toBackupSettings(form);
    expect(request.password).toBeNull();
    expect(request.destination.secretKey).toBeNull();
    expect(request.destination.environment).toEqual({ AWS_SESSION_TOKEN: '' });
    expect(request.destination).toMatchObject({ endpoint: 's3.example', bucket: 'bucket', path: 'photos', accessKey: 'KEYID' });
  });

  it('reads lists and variables line by line', () => {
    const request = toBackupSettings({
      ...EMPTY_BACKUP_FORM,
      environment: 'AZURE_ACCOUNT_NAME=photos\n\n AZURE_ACCOUNT_KEY = a=b== \n',
      options: ' azure.connections=10 \n',
      excludes: '*.tmp\n\n/srv/skip\n',
      keepDaily: '0',
      readDataPercent: '250',
      uploadLimitKib: '',
    });

    expect(request.destination.environment).toEqual({ AZURE_ACCOUNT_NAME: 'photos', AZURE_ACCOUNT_KEY: ' a=b==' });
    expect(request.destination.options).toEqual(['azure.connections=10']);
    expect(request.contents.excludes).toEqual(['*.tmp', '/srv/skip']);
    expect(request.retention.keepDaily).toBeNull();
    expect(request.check.readDataPercent).toBe(100);
  });

  it('generates long passwords without look-alike characters', () => {
    const first = generatePassword();

    expect(first).toMatch(/^[A-HJ-NP-Za-km-z2-9]{32}$/);
    expect(generatePassword()).not.toBe(first);
  });
});
