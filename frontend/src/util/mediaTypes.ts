/** Camera RAW extensions and MIME types; must match the backend's RawFormats. */
export const RAW_MIME_BY_EXTENSION: Readonly<Record<string, string>> = {
  nef: 'image/x-nikon-nef',
  nrw: 'image/x-nikon-nrw',
  cr2: 'image/x-canon-cr2',
  cr3: 'image/x-canon-cr3',
  crw: 'image/x-canon-crw',
  arw: 'image/x-sony-arw',
  srf: 'image/x-sony-srf',
  sr2: 'image/x-sony-sr2',
  raf: 'image/x-fuji-raf',
  orf: 'image/x-olympus-orf',
  rw2: 'image/x-panasonic-rw2',
  rwl: 'image/x-leica-rwl',
  pef: 'image/x-pentax-pef',
  srw: 'image/x-samsung-srw',
  dng: 'image/x-adobe-dng',
  '3fr': 'image/x-hasselblad-3fr',
  fff: 'image/x-hasselblad-fff',
  iiq: 'image/x-phaseone-iiq',
  erf: 'image/x-epson-erf',
  mrw: 'image/x-minolta-mrw',
  mos: 'image/x-leaf-mos',
  kdc: 'image/x-kodak-kdc',
  dcr: 'image/x-kodak-dcr',
  x3f: 'image/x-sigma-x3f',
};

/** File picker filter: images, videos and RAW files, which many systems do not classify as images. */
export const UPLOAD_ACCEPT = ['image/*', 'video/*', ...Object.keys(RAW_MIME_BY_EXTENSION).map((ext) => `.${ext}`)].join(',');

export function rawMimeTypeFor(fileName: string): string | undefined {
  const dot = fileName.lastIndexOf('.');
  return dot < 0 ? undefined : RAW_MIME_BY_EXTENSION[fileName.slice(dot + 1).toLowerCase()];
}
