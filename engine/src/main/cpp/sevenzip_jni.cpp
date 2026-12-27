#include <jni.h>
#include <pthread.h>
#include <sys/stat.h>
#include <unistd.h>

#include <algorithm>
#include <atomic>
#include <cerrno>
#include <cstring>
#include <functional>
#include <memory>
#include <mutex>
#include <string>
#include <vector>

#include "7zip/Archive/IArchive.h"
#include "7zip/IPassword.h"
#include "7zip/PropID.h"
#include "Common/MyCom.h"
#include "Common/MyString.h"
#include "Windows/PropVariant.h"
#include "Windows/PropVariantConv.h"

STDAPI CreateArchiver(const GUID *clsid, const GUID *iid, void **outObject);
STDAPI GetHandlerProperty2(UInt32 formatIndex, PROPID propID, PROPVARIANT *value);
STDAPI GetNumberOfFormats(UInt32 *numFormats);

namespace {

using NWindows::NCOM::CPropVariant;

// Keep in sync with SevenZipNative.Status.
enum Status : jint {
  kOk = 0,
  kUnsupported = 1,
  kCorrupt = 2,
  kPasswordRequired = 3,
  kWrongPassword = 4,
  kCancelled = 5,
  kLimitExceeded = 6,
  kIoError = 7,
  kOutOfMemory = 8,
  kInvalidOptions = 9,
  kFailed = 10,
};

// Keep in sync with SevenZipNative.Flag.
enum Flag : jint {
  kFlagDirectory = 1,
  kFlagEncrypted = 2,
  kFlagLink = 4,
};

constexpr UInt64 kUnixEpochMillis = 11644473600000ULL;
constexpr UInt32 kWindowsDirectory = 0x10;
constexpr UInt32 kWindowsArchive = 0x20;
constexpr UInt32 kUnixExtension = 0x8000;

JavaVM *g_vm = nullptr;
pthread_key_t g_detachKey;

// 7-Zip calls back from its own worker threads, which must be attached to the VM.
JNIEnv *Env() {
  JNIEnv *env = nullptr;
  if (g_vm->GetEnv(reinterpret_cast<void **>(&env), JNI_VERSION_1_6) == JNI_OK) return env;
  if (g_vm->AttachCurrentThread(&env, nullptr) != JNI_OK) return nullptr;
  pthread_setspecific(g_detachKey, env);
  return env;
}

// Local references are only valid on the thread that received them.
class GlobalRef {
 public:
  GlobalRef(JNIEnv *env, jobject object) : env_(env), object_(env->NewGlobalRef(object)) {}
  ~GlobalRef() { env_->DeleteGlobalRef(object_); }
  GlobalRef(const GlobalRef &) = delete;
  GlobalRef &operator=(const GlobalRef &) = delete;
  jobject get() const { return object_; }

 private:
  JNIEnv *env_;
  jobject object_;
};

// 7-Zip keeps UTF-16 surrogate pairs in wchar_t strings, even where wchar_t has 32 bits.
UString ToUString(JNIEnv *env, jstring value) {
  UString result;
  if (!value) return result;
  const jsize length = env->GetStringLength(value);
  std::vector<jchar> chars(static_cast<size_t>(length));
  env->GetStringRegion(value, 0, length, chars.data());
  for (const jchar c : chars) result += static_cast<wchar_t>(c);
  return result;
}

jstring ToJString(JNIEnv *env, const wchar_t *value) {
  std::vector<jchar> chars;
  for (; *value; value++) {
    const UInt32 c = static_cast<UInt32>(*value);
    if (c >= 0x10000) {
      chars.push_back(static_cast<jchar>(0xD800 + ((c - 0x10000) >> 10)));
      chars.push_back(static_cast<jchar>(0xDC00 + ((c - 0x10000) & 0x3FF)));
    } else {
      chars.push_back(static_cast<jchar>(c));
    }
  }
  return env->NewString(chars.data(), static_cast<jsize>(chars.size()));
}

// Holds the first failure of an operation, which may happen on a worker thread.
class Outcome {
 public:
  void Fail(Status status) {
    int expected = kOk;
    status_.compare_exchange_strong(expected, status);
  }

  bool CaptureException(JNIEnv *env) {
    jthrowable error = env->ExceptionOccurred();
    if (!error) return false;
    env->ExceptionClear();
    {
      std::lock_guard<std::mutex> lock(mutex_);
      if (!exception_) exception_ = static_cast<jthrowable>(env->NewGlobalRef(error));
    }
    env->DeleteLocalRef(error);
    Fail(kFailed);
    return true;
  }

  Status Finish(JNIEnv *env, HRESULT result) {
    if (exception_) {
      env->Throw(exception_);
      env->DeleteGlobalRef(exception_);
      exception_ = nullptr;
      return kFailed;
    }
    const auto status = static_cast<Status>(status_.load());
    if (status != kOk || result == S_OK) return status;
    if (result == E_OUTOFMEMORY) return kOutOfMemory;
    if (result == E_NOTIMPL) return kUnsupported;
    if (result == S_FALSE) return kCorrupt;
    if (result == E_INVALIDARG) return kInvalidOptions;
    return kFailed;
  }

  Status status() const { return static_cast<Status>(status_.load()); }

 private:
  std::atomic<int> status_{kOk};
  std::mutex mutex_;
  jthrowable exception_ = nullptr;
};

class ProgressSink {
 public:
  ProgressSink(jobject callback, jmethodID method, Outcome &outcome)
      : callback_(callback), method_(method), outcome_(outcome) {}

  void SetTotal(UInt64 total) { total_ = total; }

  HRESULT Report(UInt64 completed) {
    if (outcome_.status() != kOk) return E_ABORT;
    JNIEnv *env = Env();
    if (!env) return E_FAIL;
    const jboolean proceed = env->CallBooleanMethod(
        callback_, method_, static_cast<jlong>(completed), static_cast<jlong>(total_.load()));
    if (outcome_.CaptureException(env)) return E_ABORT;
    if (!proceed) {
      outcome_.Fail(kCancelled);
      return E_ABORT;
    }
    return S_OK;
  }

 private:
  jobject callback_;
  jmethodID method_;
  Outcome &outcome_;
  std::atomic<UInt64> total_{0};
};

HRESULT ErrnoResult() { return errno == ENOSPC || errno == EIO || errno == EBADF ? E_FAIL : HRESULT_FROM_WIN32(errno); }

Z7_CLASS_IMP_COM_1(CFdInStream, IInStream)
  Z7_IFACE_COM7_IMP(ISequentialInStream)
  int fd_ = -1;
  UInt64 position_ = 0;
  UInt64 size_ = 0;

 public:
  bool Init(int fd) {
    fd_ = fd;
    const off64_t end = lseek64(fd, 0, SEEK_END);
    if (end < 0) return false;
    size_ = static_cast<UInt64>(end);
    return true;
  }
  ~CFdInStream() {
    if (fd_ >= 0) close(fd_);
  }
};

Z7_COM7F_IMF(CFdInStream::Read(void *data, UInt32 size, UInt32 *processed)) {
  if (processed) *processed = 0;
  ssize_t count;
  do count = pread64(fd_, data, size, static_cast<off64_t>(position_));
  while (count < 0 && errno == EINTR);
  if (count < 0) return ErrnoResult();
  position_ += static_cast<UInt64>(count);
  if (processed) *processed = static_cast<UInt32>(count);
  return S_OK;
}

HRESULT ResolveSeek(Int64 offset, UInt32 origin, UInt64 size, UInt64 &position) {
  Int64 base = 0;
  if (origin == STREAM_SEEK_CUR) base = static_cast<Int64>(position);
  else if (origin == STREAM_SEEK_END) base = static_cast<Int64>(size);
  else if (origin != STREAM_SEEK_SET) return STG_E_INVALIDFUNCTION;
  Int64 target;
  if (__builtin_add_overflow(base, offset, &target) || target < 0) return HRESULT_WIN32_ERROR_NEGATIVE_SEEK;
  position = static_cast<UInt64>(target);
  return S_OK;
}

Z7_COM7F_IMF(CFdInStream::Seek(Int64 offset, UInt32 origin, UInt64 *newPosition)) {
  RINOK(ResolveSeek(offset, origin, size_, position_))
  if (newPosition) *newPosition = position_;
  return S_OK;
}

Z7_CLASS_IMP_COM_1(CFdSequentialInStream, ISequentialInStream)
  int fd_ = -1;
  Outcome *outcome_ = nullptr;
  UInt64 remaining_ = 0;
  std::function<void()> onChanged_;

 public:
  void Init(int fd, UInt64 size, Outcome *outcome, std::function<void()> onChanged) {
    fd_ = fd;
    remaining_ = size;
    outcome_ = outcome;
    onChanged_ = std::move(onChanged);
  }
  ~CFdSequentialInStream() {
    if (fd_ >= 0) close(fd_);
  }
};

Z7_COM7F_IMF(CFdSequentialInStream::Read(void *data, UInt32 size, UInt32 *processed)) {
  if (processed) *processed = 0;
  ssize_t count;
  do count = read(fd_, data, size);
  while (count < 0 && errno == EINTR);
  if (count < 0) {
    outcome_->Fail(kIoError);
    return E_FAIL;
  }
  if (static_cast<UInt64>(count) > remaining_ || (count == 0 && size != 0 && remaining_ != 0)) {
    onChanged_();
    return E_ABORT;
  }
  remaining_ -= static_cast<UInt64>(count);
  if (processed) *processed = static_cast<UInt32>(count);
  return S_OK;
}

Z7_CLASS_IMP_COM_1(CFdOutStream, IOutStream)
  Z7_IFACE_COM7_IMP(ISequentialOutStream)
  int fd_ = -1;
  UInt64 position_ = 0;
  UInt64 size_ = 0;
  Outcome *outcome_ = nullptr;

 public:
  void Init(int fd, Outcome *outcome) {
    fd_ = fd;
    outcome_ = outcome;
  }
  ~CFdOutStream() {
    if (fd_ >= 0) close(fd_);
  }
};

Z7_COM7F_IMF(CFdOutStream::Write(const void *data, UInt32 size, UInt32 *processed)) {
  if (processed) *processed = 0;
  ssize_t count;
  do count = pwrite64(fd_, data, size, static_cast<off64_t>(position_));
  while (count < 0 && errno == EINTR);
  if (count < 0 || (count == 0 && size != 0)) {
    outcome_->Fail(kIoError);
    return E_FAIL;
  }
  position_ += static_cast<UInt64>(count);
  size_ = std::max(size_, position_);
  if (processed) *processed = static_cast<UInt32>(count);
  return S_OK;
}

Z7_COM7F_IMF(CFdOutStream::Seek(Int64 offset, UInt32 origin, UInt64 *newPosition)) {
  RINOK(ResolveSeek(offset, origin, size_, position_))
  if (newPosition) *newPosition = position_;
  return S_OK;
}

Z7_COM7F_IMF(CFdOutStream::SetSize(UInt64 newSize)) {
  if (ftruncate64(fd_, static_cast<off64_t>(newSize)) != 0) {
    outcome_->Fail(kIoError);
    return E_FAIL;
  }
  size_ = newSize;
  return S_OK;
}

struct OutputBudget {
  UInt64 limit;
  UInt64 written = 0;
};

Z7_CLASS_IMP_COM_1(CExtractOutStream, ISequentialOutStream)
  int fd_ = -1;
  OutputBudget *budget_ = nullptr;
  Outcome *outcome_ = nullptr;

 public:
  void Init(int fd, OutputBudget *budget, Outcome *outcome) {
    fd_ = fd;
    budget_ = budget;
    outcome_ = outcome;
  }
  bool Close() {
    const int fd = fd_;
    fd_ = -1;
    return fd < 0 || close(fd) == 0;
  }
  ~CExtractOutStream() { Close(); }
};

Z7_COM7F_IMF(CExtractOutStream::Write(const void *data, UInt32 size, UInt32 *processed)) {
  if (processed) *processed = 0;
  if (size > budget_->limit - budget_->written) {
    outcome_->Fail(kLimitExceeded);
    return E_ABORT;
  }
  UInt32 done = 0;
  while (done < size) {
    const ssize_t count = write(fd_, static_cast<const char *>(data) + done, size - done);
    if (count < 0 && errno == EINTR) continue;
    if (count <= 0) {
      outcome_->Fail(kIoError);
      return E_FAIL;
    }
    done += static_cast<UInt32>(count);
  }
  budget_->written += done;
  if (processed) *processed = done;
  return S_OK;
}

class CPassword {
 public:
  bool defined = false;
  bool asked = false;
  UString value;

  void Set(JNIEnv *env, jstring password) {
    defined = password != nullptr;
    value = ToUString(env, password);
  }

  HRESULT Provide(BSTR *password) {
    asked = true;
    *password = nullptr;
    if (!defined) return E_ABORT;
    *password = SysAllocString(value);
    return *password ? S_OK : E_OUTOFMEMORY;
  }
};

class COpenCallback Z7_final : public IArchiveOpenCallback, public ICryptoGetTextPassword, public CMyUnknownImp {
  Z7_IFACES_IMP_UNK_2(IArchiveOpenCallback, ICryptoGetTextPassword)
 public:
  CPassword password;
};

Z7_COM7F_IMF(COpenCallback::SetTotal(const UInt64 *, const UInt64 *)) { return S_OK; }
Z7_COM7F_IMF(COpenCallback::SetCompleted(const UInt64 *, const UInt64 *)) { return S_OK; }
Z7_COM7F_IMF(COpenCallback::CryptoGetTextPassword(BSTR *value)) { return password.Provide(value); }

class CExtractCallback Z7_final : public IArchiveExtractCallback, public ICryptoGetTextPassword, public CMyUnknownImp {
  Z7_IFACES_IMP_UNK_2(IArchiveExtractCallback, ICryptoGetTextPassword)
  Z7_IFACE_COM7_IMP(IProgress)

 public:
  CPassword password;
  Outcome outcome;
  OutputBudget budget{};
  jobject callback = nullptr;
  jmethodID openMethod = nullptr;
  jmethodID resultMethod = nullptr;
  std::unique_ptr<ProgressSink> progress;

 private:
  CMyComPtr<ISequentialOutStream> stream_;
  CExtractOutStream *streamSpec_ = nullptr;
  UInt32 index_ = 0;
  bool extracting_ = false;
  bool testing_ = false;
};

Z7_COM7F_IMF(CExtractCallback::SetTotal(UInt64 total)) {
  progress->SetTotal(total);
  return S_OK;
}

Z7_COM7F_IMF(CExtractCallback::SetCompleted(const UInt64 *completed)) {
  return completed ? progress->Report(*completed) : S_OK;
}

Z7_COM7F_IMF(CExtractCallback::GetStream(UInt32 index, ISequentialOutStream **outStream, Int32 askMode)) {
  *outStream = nullptr;
  stream_.Release();
  streamSpec_ = nullptr;
  index_ = index;
  extracting_ = askMode == NArchive::NExtract::NAskMode::kExtract;
  // Handlers switch to test mode to report files that they already know are damaged.
  testing_ = askMode == NArchive::NExtract::NAskMode::kTest;
  if (!extracting_) return S_OK;
  JNIEnv *env = Env();
  if (!env) return E_FAIL;
  const jint fd = env->CallIntMethod(callback, openMethod, static_cast<jint>(index));
  if (outcome.CaptureException(env)) return E_ABORT;
  if (fd < 0) {
    extracting_ = false;
    return S_OK;
  }
  streamSpec_ = new CExtractOutStream;
  stream_ = streamSpec_;
  streamSpec_->Init(fd, &budget, &outcome);
  CMyComPtr<ISequentialOutStream> result = stream_;
  *outStream = result.Detach();
  return S_OK;
}

Z7_COM7F_IMF(CExtractCallback::PrepareOperation(Int32)) { return S_OK; }

Z7_COM7F_IMF(CExtractCallback::SetOperationResult(Int32 result)) {
  if (streamSpec_ && !streamSpec_->Close()) {
    outcome.Fail(kIoError);
    return E_FAIL;
  }
  stream_.Release();
  streamSpec_ = nullptr;
  const bool report = extracting_ || (testing_ && result != NArchive::NExtract::NOperationResult::kOK);
  extracting_ = testing_ = false;
  if (!report) return S_OK;
  JNIEnv *env = Env();
  if (!env) return E_FAIL;
  env->CallVoidMethod(callback, resultMethod, static_cast<jint>(index_), static_cast<jint>(result));
  return outcome.CaptureException(env) ? E_ABORT : S_OK;
}

Z7_COM7F_IMF(CExtractCallback::CryptoGetTextPassword(BSTR *value)) {
  const HRESULT result = password.Provide(value);
  if (result == E_ABORT) outcome.Fail(kPasswordRequired);
  return result;
}

struct SourceItem {
  UString path;
  bool directory;
  UInt64 size;
  jlong modifiedMillis;
};

class CUpdateCallback Z7_final : public IArchiveUpdateCallback, public ICryptoGetTextPassword2, public CMyUnknownImp {
  Z7_IFACES_IMP_UNK_2(IArchiveUpdateCallback, ICryptoGetTextPassword2)
  Z7_IFACE_COM7_IMP(IProgress)

 public:
  CPassword password;
  Outcome outcome;
  std::vector<SourceItem> items;
  jobject callback = nullptr;
  jmethodID openMethod = nullptr;
  jmethodID changedMethod = nullptr;
  std::unique_ptr<ProgressSink> progress;
};

Z7_COM7F_IMF(CUpdateCallback::SetTotal(UInt64 total)) {
  progress->SetTotal(total);
  return S_OK;
}

Z7_COM7F_IMF(CUpdateCallback::SetCompleted(const UInt64 *completed)) {
  return completed ? progress->Report(*completed) : S_OK;
}

Z7_COM7F_IMF(CUpdateCallback::GetUpdateItemInfo(UInt32, Int32 *newData, Int32 *newProps, UInt32 *indexInArchive)) {
  if (newData) *newData = 1;
  if (newProps) *newProps = 1;
  if (indexInArchive) *indexInArchive = static_cast<UInt32>(-1);
  return S_OK;
}

Z7_COM7F_IMF(CUpdateCallback::GetProperty(UInt32 index, PROPID propID, PROPVARIANT *value)) {
  const SourceItem &item = items[index];
  const UInt32 mode = item.directory ? (S_IFDIR | 0755) : (S_IFREG | 0644);
  CPropVariant prop;
  switch (propID) {
    case kpidIsAnti: prop = false; break;
    case kpidPath: prop = item.path; break;
    case kpidIsDir: prop = item.directory; break;
    case kpidSize: prop = item.size; break;
    case kpidPosixAttrib: prop = mode; break;
    case kpidAttrib:
      prop = (item.directory ? kWindowsDirectory : kWindowsArchive) | kUnixExtension | (mode << 16);
      break;
    case kpidMTime:
      if (item.modifiedMillis > 0) {
        const UInt64 ticks = (static_cast<UInt64>(item.modifiedMillis) + kUnixEpochMillis) * 10000;
        FILETIME time;
        time.dwLowDateTime = static_cast<DWORD>(ticks);
        time.dwHighDateTime = static_cast<DWORD>(ticks >> 32);
        prop.SetAsTimeFrom_FT_Prec(time, k_PropVar_TimePrec_0);
      }
      break;
  }
  prop.Detach(value);
  return S_OK;
}

Z7_COM7F_IMF(CUpdateCallback::GetStream(UInt32 index, ISequentialInStream **inStream)) {
  *inStream = nullptr;
  if (items[index].directory) return S_OK;
  JNIEnv *env = Env();
  if (!env) return E_FAIL;
  const jint fd = env->CallIntMethod(callback, openMethod, static_cast<jint>(index));
  if (outcome.CaptureException(env)) return E_ABORT;
  if (fd < 0) {
    outcome.Fail(kIoError);
    return E_ABORT;
  }
  auto *spec = new CFdSequentialInStream;
  CMyComPtr<ISequentialInStream> stream = spec;
  spec->Init(fd, items[index].size, &outcome, [this, index] {
    JNIEnv *env = Env();
    if (env) {
      env->CallVoidMethod(callback, changedMethod, static_cast<jint>(index));
      outcome.CaptureException(env);
    }
    outcome.Fail(kFailed);
  });
  *inStream = stream.Detach();
  return S_OK;
}

Z7_COM7F_IMF(CUpdateCallback::SetOperationResult(Int32)) { return S_OK; }

Z7_COM7F_IMF(CUpdateCallback::CryptoGetTextPassword2(Int32 *isDefined, BSTR *value)) {
  *isDefined = password.defined;
  *value = nullptr;
  return password.defined ? password.Provide(value) : S_OK;
}

template <typename T>
HRESULT CreateHandler(const char *name, const GUID &iid, CMyComPtr<T> &handler) {
  UInt32 count = 0;
  RINOK(GetNumberOfFormats(&count))
  for (UInt32 i = 0; i < count; i++) {
    CPropVariant formatName;
    RINOK(GetHandlerProperty2(i, NArchive::NHandlerPropID::kName, &formatName))
    if (formatName.vt != VT_BSTR || !StringsAreEqual_Ascii(formatName.bstrVal, name)) continue;
    CPropVariant classId;
    RINOK(GetHandlerProperty2(i, NArchive::NHandlerPropID::kClassID, &classId))
    if (classId.vt != VT_BSTR || SysStringByteLen(classId.bstrVal) != sizeof(GUID)) return E_FAIL;
    GUID guid;
    memcpy(&guid, classId.bstrVal, sizeof(guid));
    return CreateArchiver(&guid, &iid, reinterpret_cast<void **>(&handler));
  }
  return E_NOTIMPL;
}

const char *DetectFormat(int fd) {
  unsigned char head[8] = {};
  const ssize_t count = pread64(fd, head, sizeof(head), 0);
  auto matches = [&](const char *signature, size_t size) {
    return count >= static_cast<ssize_t>(size) && memcmp(head, signature, size) == 0;
  };
  if (matches("7z\xBC\xAF\x27\x1C", 6)) return "7z";
  if (matches("Rar!\x1A\x07\x01\x00", 8)) return "Rar5";
  if (matches("Rar!\x1A\x07\x00", 7)) return "Rar";
  if (matches("PK\x03\x04", 4) || matches("PK\x05\x06", 4) || matches("PK\x07\x08", 4)) return "zip";
  if (matches("xar!", 4)) return "Xar";
  return nullptr;
}

struct OpenArchive {
  CMyComPtr<IInArchive> handler;
  const char *format;
};

bool BoolProperty(IInArchive *archive, UInt32 index, PROPID id) {
  CPropVariant prop;
  return archive->GetProperty(index, id, &prop) == S_OK && prop.vt == VT_BOOL && prop.boolVal != VARIANT_FALSE;
}

jlong SizeProperty(IInArchive *archive, UInt32 index, PROPID id) {
  CPropVariant prop;
  UInt64 value = 0;
  if (archive->GetProperty(index, id, &prop) != S_OK || !ConvertPropVariantToUInt64(prop, value)) return -1;
  return static_cast<jlong>(value);
}

bool HasText(IInArchive *archive, UInt32 index, PROPID id) {
  CPropVariant prop;
  return archive->GetProperty(index, id, &prop) == S_OK && prop.vt == VT_BSTR && prop.bstrVal[0] != 0;
}

bool IsLink(IInArchive *archive, UInt32 index) {
  if (HasText(archive, index, kpidSymLink) || HasText(archive, index, kpidHardLink)) return true;
  CPropVariant posix;
  if (archive->GetProperty(index, kpidPosixAttrib, &posix) == S_OK && posix.vt == VT_UI4)
    return S_ISLNK(posix.ulVal);
  CPropVariant attrib;
  return archive->GetProperty(index, kpidAttrib, &attrib) == S_OK && attrib.vt == VT_UI4 &&
         (attrib.ulVal & kUnixExtension) && S_ISLNK(attrib.ulVal >> 16);
}

jlong ModifiedMillis(IInArchive *archive, UInt32 index) {
  CPropVariant prop;
  if (archive->GetProperty(index, kpidMTime, &prop) != S_OK || prop.vt != VT_FILETIME) return -1;
  const UInt64 ticks = (static_cast<UInt64>(prop.filetime.dwHighDateTime) << 32) | prop.filetime.dwLowDateTime;
  const UInt64 millis = ticks / 10000;
  return millis < kUnixEpochMillis ? -1 : static_cast<jlong>(millis - kUnixEpochMillis);
}

CPropVariant ParseOption(const UString &text) {
  CPropVariant value;
  bool numeric = !text.IsEmpty() && text.Len() <= 9;
  UInt32 number = 0;
  for (unsigned i = 0; numeric && i < text.Len(); i++) {
    numeric = text[i] >= L'0' && text[i] <= L'9';
    number = number * 10 + static_cast<UInt32>(text[i] - L'0');
  }
  if (numeric) value = number;
  else value = text;
  return value;
}

HRESULT ApplyOptions(JNIEnv *env, IOutArchive *archive, jobjectArray names, jobjectArray values) {
  const jsize count = env->GetArrayLength(names);
  if (count == 0) return S_OK;
  CMyComPtr<ISetProperties> properties;
  archive->QueryInterface(IID_ISetProperties, reinterpret_cast<void **>(&properties));
  if (!properties) return E_INVALIDARG;
  std::vector<UString> nameStrings;
  std::vector<CPropVariant> variants;
  for (jsize i = 0; i < count; i++) {
    auto name = static_cast<jstring>(env->GetObjectArrayElement(names, i));
    auto value = static_cast<jstring>(env->GetObjectArrayElement(values, i));
    nameStrings.push_back(ToUString(env, name));
    variants.push_back(ParseOption(ToUString(env, value)));
    env->DeleteLocalRef(name);
    env->DeleteLocalRef(value);
  }
  std::vector<const wchar_t *> pointers;
  for (const auto &name : nameStrings) pointers.push_back(name.Ptr());
  return properties->SetProperties(pointers.data(), variants.data(), static_cast<UInt32>(count));
}

template <typename Body>
HRESULT Guard(Body body) {
  try {
    return body();
  } catch (const std::bad_alloc &) {
    return E_OUTOFMEMORY;
  } catch (...) {
    return E_FAIL;
  }
}

}  // namespace

extern "C" {

JNIEXPORT jint JNI_OnLoad(JavaVM *vm, void *) {
  g_vm = vm;
  pthread_key_create(&g_detachKey, [](void *) { g_vm->DetachCurrentThread(); });
  return JNI_VERSION_1_6;
}

#define NATIVE(type, name) JNIEXPORT type JNICALL Java_io_github_oloko64_morsa_engine_SevenZipNative_##name

NATIVE(jstring, detect)(JNIEnv *env, jobject, jint fd) {
  const char *format = DetectFormat(fd);
  return format ? env->NewStringUTF(format) : nullptr;
}

// Takes ownership of fd. Writes the archive handle to handleOut[0].
NATIVE(jint, open)(JNIEnv *env, jobject, jint fd, jstring password, jlongArray handleOut) {
  auto *streamSpec = new CFdInStream;
  CMyComPtr<IInStream> stream = streamSpec;
  if (!streamSpec->Init(fd)) return kIoError;
  const char *format = DetectFormat(fd);
  if (!format) return kUnsupported;

  auto archive = std::make_unique<OpenArchive>();
  archive->format = format;
  auto *callbackSpec = new COpenCallback;
  CMyComPtr<IArchiveOpenCallback> callback = callbackSpec;
  callbackSpec->password.Set(env, password);

  const HRESULT result = Guard([&] {
    RINOK(CreateHandler(format, IID_IInArchive, archive->handler))
    const UInt64 scanSize = 0;
    return archive->handler->Open(stream, &scanSize, callback);
  });
  if (result != S_OK) {
    if (callbackSpec->password.asked) return password ? kWrongPassword : kPasswordRequired;
    return Outcome().Finish(env, result);
  }
  const auto handle = reinterpret_cast<jlong>(archive.release());
  env->SetLongArrayRegion(handleOut, 0, 1, &handle);
  return kOk;
}

NATIVE(void, close)(JNIEnv *, jobject, jlong handle) {
  auto *archive = reinterpret_cast<OpenArchive *>(handle);
  Guard([&] { return archive->handler->Close(); });
  delete archive;
}

// True when 7-Zip could open the archive but found it incomplete or damaged.
NATIVE(jboolean, isDamaged)(JNIEnv *, jobject, jlong handle) {
  CPropVariant flags;
  IInArchive *archive = reinterpret_cast<OpenArchive *>(handle)->handler;
  if (archive->GetArchiveProperty(kpidErrorFlags, &flags) != S_OK || flags.vt != VT_UI4) return JNI_FALSE;
  return flags.ulVal != 0;
}

NATIVE(jint, count)(JNIEnv *, jobject, jlong handle) {
  UInt32 count = 0;
  reinterpret_cast<OpenArchive *>(handle)->handler->GetNumberOfItems(&count);
  return static_cast<jint>(count);
}

NATIVE(void, list)
(JNIEnv *env, jobject, jlong handle, jobjectArray paths, jlongArray sizes, jlongArray times, jintArray flags) {
  IInArchive *archive = reinterpret_cast<OpenArchive *>(handle)->handler;
  const jsize count = env->GetArrayLength(paths);
  std::vector<jlong> sizeValues(static_cast<size_t>(count));
  std::vector<jlong> timeValues(static_cast<size_t>(count));
  std::vector<jint> flagValues(static_cast<size_t>(count));
  for (jsize i = 0; i < count; i++) {
    const auto index = static_cast<UInt32>(i);
    CPropVariant path;
    archive->GetProperty(index, kpidPath, &path);
    jstring text = ToJString(env, path.vt == VT_BSTR ? path.bstrVal : L"");
    if (!text) return;
    env->SetObjectArrayElement(paths, i, text);
    env->DeleteLocalRef(text);
    sizeValues[index] = SizeProperty(archive, index, kpidSize);
    timeValues[index] = ModifiedMillis(archive, index);
    flagValues[index] = (BoolProperty(archive, index, kpidIsDir) ? kFlagDirectory : 0) |
                        (BoolProperty(archive, index, kpidEncrypted) ? kFlagEncrypted : 0) |
                        (IsLink(archive, index) ? kFlagLink : 0);
  }
  env->SetLongArrayRegion(sizes, 0, count, sizeValues.data());
  env->SetLongArrayRegion(times, 0, count, timeValues.data());
  env->SetIntArrayRegion(flags, 0, count, flagValues.data());
}

// indices must be sorted in ascending order.
NATIVE(jint, extract)
(JNIEnv *env, jobject, jlong handle, jintArray indices, jstring password, jlong maxBytes, jobject callback) {
  IInArchive *archive = reinterpret_cast<OpenArchive *>(handle)->handler;
  std::vector<jint> selected(static_cast<size_t>(env->GetArrayLength(indices)));
  env->GetIntArrayRegion(indices, 0, static_cast<jsize>(selected.size()), selected.data());

  auto *spec = new CExtractCallback;
  CMyComPtr<IArchiveExtractCallback> extractCallback = spec;
  const GlobalRef callbackRef(env, callback);
  jclass type = env->GetObjectClass(callback);
  spec->callback = callbackRef.get();
  spec->openMethod = env->GetMethodID(type, "openOutput", "(I)I");
  spec->resultMethod = env->GetMethodID(type, "onResult", "(II)V");
  jmethodID progressMethod = env->GetMethodID(type, "onProgress", "(JJ)Z");
  if (env->ExceptionCheck()) return kFailed;
  spec->progress = std::make_unique<ProgressSink>(callbackRef.get(), progressMethod, spec->outcome);
  spec->password.Set(env, password);
  spec->budget.limit = static_cast<UInt64>(maxBytes);

  const HRESULT result = Guard([&] {
    return archive->Extract(reinterpret_cast<const UInt32 *>(selected.data()),
                            static_cast<UInt32>(selected.size()), 0, extractCallback);
  });
  return spec->outcome.Finish(env, result);
}

// Takes ownership of fd, which must be seekable.
NATIVE(jint, create)
(JNIEnv *env, jobject, jint fd, jstring format, jobjectArray optionNames, jobjectArray optionValues,
 jobjectArray paths, jbooleanArray directories, jlongArray sizes, jlongArray times, jstring password,
 jobject callback) {
  auto *spec = new CUpdateCallback;
  CMyComPtr<IArchiveUpdateCallback> updateCallback = spec;
  auto *outSpec = new CFdOutStream;
  CMyComPtr<IOutStream> out = outSpec;
  outSpec->Init(fd, &spec->outcome);

  const jsize count = env->GetArrayLength(paths);
  std::vector<jboolean> directoryValues(static_cast<size_t>(count));
  std::vector<jlong> sizeValues(static_cast<size_t>(count));
  std::vector<jlong> timeValues(static_cast<size_t>(count));
  env->GetBooleanArrayRegion(directories, 0, count, directoryValues.data());
  env->GetLongArrayRegion(sizes, 0, count, sizeValues.data());
  env->GetLongArrayRegion(times, 0, count, timeValues.data());
  for (jsize i = 0; i < count; i++) {
    const auto index = static_cast<size_t>(i);
    auto path = static_cast<jstring>(env->GetObjectArrayElement(paths, i));
    spec->items.push_back({ToUString(env, path), directoryValues[index] != JNI_FALSE,
                           static_cast<UInt64>(sizeValues[index]), timeValues[index]});
    env->DeleteLocalRef(path);
  }

  const GlobalRef callbackRef(env, callback);
  jclass type = env->GetObjectClass(callback);
  spec->callback = callbackRef.get();
  spec->openMethod = env->GetMethodID(type, "openInput", "(I)I");
  spec->changedMethod = env->GetMethodID(type, "onSourceChanged", "(I)V");
  jmethodID progressMethod = env->GetMethodID(type, "onProgress", "(JJ)Z");
  if (env->ExceptionCheck()) return kFailed;
  spec->progress = std::make_unique<ProgressSink>(callbackRef.get(), progressMethod, spec->outcome);
  spec->password.Set(env, password);

  const char *formatChars = env->GetStringUTFChars(format, nullptr);
  const std::string formatName = formatChars;
  env->ReleaseStringUTFChars(format, formatChars);

  const HRESULT result = Guard([&] {
    CMyComPtr<IOutArchive> archive;
    RINOK(CreateHandler(formatName.c_str(), IID_IOutArchive, archive))
    if (ApplyOptions(env, archive, optionNames, optionValues) != S_OK) return static_cast<HRESULT>(E_INVALIDARG);
    return archive->UpdateItems(out, static_cast<UInt32>(count), updateCallback);
  });
  return spec->outcome.Finish(env, result);
}

}  // extern "C"
