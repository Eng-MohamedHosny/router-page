/**
 * User-facing strings owned by the main process (tab titles, toasts, native dialogs, loading stages,
 * and router-save validation messages). Pure plain objects — zero i18n library overhead.
 *
 * `MAIN_AR` is typed against `MainStrings` derived from `MAIN_EN`, so any missing key or mismatched
 * function signature is a compile error.
 *
 * Deliberately NOT here (kept in English): log lines, self-test output, Copy-report diagnostic text,
 * Chromium net error codes, and technical error lines.
 */
import type { InternalPage, ResolvedLanguage } from '../../shared/contract';

type Widen<T> =
  T extends (...args: infer A) => string ? (...args: A) => string :
  T extends string ? string :
  T extends Record<string, unknown> ? { readonly [K in keyof T]: Widen<T[K]> } :
  T;

export const MAIN_EN = {
  pageTitles: {
    start: 'New router tab',
    routers: 'My routers',
    settings: 'Settings',
    onboarding: 'Welcome',
  } satisfies Record<InternalPage, string>,
  previewTitle: 'Print preview',
  routerPageFallback: 'Router page',
  tooManyTabs: 'Too many tabs are open',
  tooManyWindows: 'Too many windows are open',
  cannotSaveAddress: 'That address cannot be saved',
  routerNoLongerSaved: 'That router is no longer saved',
  // sign-in toasts
  signInFailed: 'Saved sign-in failed — sign in manually',
  signInUnsupported: 'Auto sign-in isn’t supported for this router yet',
  signInUncertain: "Couldn't confirm sign-in — check the page",
  signInCaptcha: 'This router asks for a code — sign in manually',
  signInBusy: 'Signed in elsewhere — sign out there or wait',
  signInNotUsed: 'Saved sign-in not used — sign in manually',
  // zoom & browsing data
  zoomToast: (pct: number) => `Zoom ${pct}%`,
  browsingDataCleared: 'Browsing data cleared',
  browsingDataClearFailed: 'Could not clear browsing data',
  // print & print preview
  printUsePreviewBtn: 'Use the print button at the top of the preview',
  printOpenRouterFirst: 'Open a router page to print it',
  printPreparing: 'Preparing the print preview…',
  previewNotOpen: 'Preview is no longer open',
  previewSourceClosed: 'Source router page was closed',
  previewAlreadyUpdating: 'Preview is already updating',
  previewClosed: 'Preview closed',
  previewUpdateFailed: 'Could not update preview',
  savePdfTitle: 'Save PDF',
  savePdfFilter: 'PDF Document',
  savePdfOk: (file: string) => `Saved ${file}`,
  savePdfFailed: 'Could not save the PDF',
  printFailed: 'Printing failed — check the printer',
  printOpening: 'Opening the print window…',
  printOpeningTaskbar: 'Print window opening — see the taskbar',
  // loading pipeline stages
  stageFind: (ip: string) => `Finding ${ip} on your network`,
  stageTls: 'Agreeing on the router’s old security',
  stageTlsWith: (tls: string) => `Agreeing on the router’s old security (${tls})`,
  stageTlsPlain: 'No encryption: plain HTTP',
  stageSignInAs: (user: string) => `Signing in as ${user}`,
  stageSignInPage: 'Loading the sign-in page',
  stagePage: 'Opening the page',
  // native dialogs
  publicAddrTitle: 'Public address',
  publicAddrMessage: 'Router Page only opens router (private network) addresses.',
  publicAddrDetail: (host: string) => `Open ${host} in your system browser instead?`,
  openInSystemBrowser: 'Open in system browser',
  cancel: 'Cancel',
  cannotStartTitle: 'Router Page cannot start',
  // router draft / store validation messages
  valInvalidRequest: 'Invalid request.',
  valUnknownRouter: 'Unknown router.',
  valAddName: 'Add a name.',
  valNameTooLong: 'That name is too long.',
  valEnterLocalIp: 'Enter a local network IP address, such as 192.168.1.1.',
  valAddIp: 'Add an IP address.',
  valChooseIcon: 'Choose an icon.',
  valUserTooLong: 'That username is too long.',
  valPassTooLong: 'That password is too long.',
  valAddressTaken: (name: string) => `Already saved as ${name}`,
  valRouterGone: 'That router no longer exists.',
  valMaxRouters: (n: number) => `You can save up to ${n} routers.`,
  valEnterPassword: 'Enter the router password.',
  valNoEncryption: 'Windows encryption is not available on this PC, so the password was not saved. Turn "Remember sign-in" off to save the router.',
  valDiskWriteFailed: 'Could not write to disk.',
  // updater
  updaterDisabled: 'Updates are disabled in this build.',
  updaterTlsManual: 'Secure connection failed — download manually from the releases page.',
} as const;

export type MainStrings = Widen<typeof MAIN_EN>;

export const MAIN_AR: MainStrings = {
  pageTitles: {
    start: 'تبويب راوتر جديد',
    routers: 'راوتراتي',
    settings: 'الإعدادات',
    onboarding: 'مرحباً',
  },
  previewTitle: 'معاينة الطباعة',
  routerPageFallback: 'صفحة الراوتر',
  tooManyTabs: 'يوجد عدد كبير جداً من التبويبات المفتوحة',
  tooManyWindows: 'يوجد عدد كبير جداً من النوافذ المفتوحة',
  cannotSaveAddress: 'لا يمكن حفظ هذا العنوان',
  routerNoLongerSaved: 'هذا الراوتر لم يعد محفوظاً',
  // sign-in toasts
  signInFailed: 'فشل تسجيل الدخول المحفوظ — سجّل الدخول يدوياً',
  signInUnsupported: 'تسجيل الدخول التلقائي غير مدعوم لهذا الراوتر حالياً',
  signInUncertain: 'تعذّر التأكد من تسجيل الدخول — راجع الصفحة',
  signInCaptcha: 'يطلب هذا الراوتر رمز تحقق — سجّل الدخول يدوياً',
  signInBusy: 'الحساب مسجّل دخوله في مكان آخر — سجّل الخروج هناك أو انتظر',
  signInNotUsed: 'لم يُستخدم تسجيل الدخول المحفوظ — سجّل الدخول يدوياً',
  // zoom & browsing data
  zoomToast: (pct: number) => `التكبير ${pct}%`,
  browsingDataCleared: 'تم مسح بيانات التصفح',
  browsingDataClearFailed: 'تعذّر مسح بيانات التصفح',
  // print & print preview
  printUsePreviewBtn: 'استخدم زر الطباعة في أعلى المعاينة',
  printOpenRouterFirst: 'افتح صفحة راوتر أولاً لطباعتها',
  printPreparing: 'جارٍ تجهيز معاينة الطباعة…',
  previewNotOpen: 'المعاينة لم تعد مفتوحة',
  previewSourceClosed: 'تم إغلاق صفحة الراوتر الأصلية',
  previewAlreadyUpdating: 'جارٍ تحديث المعاينة بالفعل',
  previewClosed: 'تم إغلاق المعاينة',
  previewUpdateFailed: 'تعذّر تحديث المعاينة',
  savePdfTitle: 'حفظ PDF',
  savePdfFilter: 'مستند PDF',
  savePdfOk: (file: string) => `تم حفظ ${file}`,
  savePdfFailed: 'تعذّر حفظ ملف PDF',
  printFailed: 'فشلت الطباعة — تأكد من الطابعة',
  printOpening: 'جارٍ فتح نافذة الطباعة…',
  printOpeningTaskbar: 'جارٍ فتح نافذة الطباعة — راجع شريط المهام',
  // loading pipeline stages
  stageFind: (ip: string) => `جارٍ البحث عن ${ip} على شبكتك`,
  stageTls: 'جارٍ التوافق على أمان الراوتر القديم',
  stageTlsWith: (tls: string) => `جارٍ التوافق على أمان الراوتر القديم (${tls})`,
  stageTlsPlain: 'بدون تشفير: اتصال HTTP عادي',
  stageSignInAs: (user: string) => `جارٍ تسجيل الدخول باسم ${user}`,
  stageSignInPage: 'جارٍ تحميل صفحة تسجيل الدخول',
  stagePage: 'جارٍ فتح الصفحة',
  // native dialogs
  publicAddrTitle: 'عنوان عام',
  publicAddrMessage: 'يفتح Router Page عناوين الراوتر (الشبكة المحلية) فقط.',
  publicAddrDetail: (host: string) => `هل تريد فتح ${host} في متصفح النظام بدلاً من ذلك؟`,
  openInSystemBrowser: 'الفتح في متصفح النظام',
  cancel: 'إلغاء',
  cannotStartTitle: 'تعذّر تشغيل Router Page',
  // router draft / store validation messages
  valInvalidRequest: 'طلب غير صالح.',
  valUnknownRouter: 'راوتر غير معروف.',
  valAddName: 'أضف اسماً للراوتر.',
  valNameTooLong: 'هذا الاسم طويل جداً.',
  valEnterLocalIp: 'أدخل عنوان IP على الشبكة المحلية، مثل 192.168.1.1.',
  valAddIp: 'أدخل عنوان IP.',
  valChooseIcon: 'اختر أيقونة.',
  valUserTooLong: 'اسم المستخدم طويل جداً.',
  valPassTooLong: 'كلمة المرور طويلة جداً.',
  valAddressTaken: (name: string) => `محفوظ بالفعل باسم ${name}`,
  valRouterGone: 'هذا الراوتر لم يعد موجوداً.',
  valMaxRouters: (n: number) => `يمكنك حفظ حتى ${n} راوتر.`,
  valEnterPassword: 'أدخل كلمة مرور الراوتر.',
  valNoEncryption: 'تشفير Windows غير متاح على هذا الجهاز، لذا لم تُحفظ كلمة المرور. أوقف «تذكّر بيانات الدخول» لحفظ الراوتر.',
  valDiskWriteFailed: 'تعذّر الحفظ على القرص.',
  // updater
  updaterDisabled: 'التحديثات معطّلة في هذه النسخة.',
  updaterTlsManual: 'فشل الاتصال الآمن — نزّل التحديث يدوياً من صفحة الإصدارات.',
};

export function mainStrings(lang: ResolvedLanguage = 'en'): MainStrings {
  return lang === 'ar' ? MAIN_AR : MAIN_EN;
}
