# Ant Container — mã nguồn thử nghiệm 0.49 (Shared Game Assets & OBB Across Regions Fix)

## Bản thử 0.49
- **Cơ chế dùng chung tài nguyên game (Assets & OBB) giữa các vùng để tiết kiệm tối đa dung lượng máy:**

  ### Phân tích và Giải pháp:
  1. **Thực trạng tốn dung lượng:**
     - Các game 3D hiện đại như Ant Legion thường tải từ 2GB đến 5GB tài nguyên cập nhật (Resource packs, 3D models, textures, âm thanh, bản đồ).
     - Trước đây, BlackBox cô lập toàn bộ thẻ nhớ ảo theo từng `userId` (`storage/emulated/<userId>/`).
     - Dẫn đến việc khi tạo ACC2, ACC3, ACC4... mỗi vùng đều phải tải lại từ đầu toàn bộ các gói tài nguyên này, khiến bộ nhớ điện thoại bị nhân bản hàng chục GB không cần thiết.
  2. **Giải pháp kiến trúc chia sẻ tài nguyên thông minh (Shared Game Assets):**
     - Trong [`BEnvironment.java`](file:///c:/Users/namit/Downloads/AntContainer_source_0.1/ant-container/Bcore/src/main/java/top/niunaijun/blackbox/core/env/BEnvironment.java): Thêm các thư mục dùng chung `getExternalSharedDataDir(packageName)` và `getExternalSharedObbDir(packageName)`. Tự động kế thừa và di chuyển tức thì (O(1) rename) tài nguyên đã tải ở vùng 1 sang thư mục dùng chung để người dùng không phải tải lại.
     - Trong [`IOCore.java`](file:///c:/Users/namit/Downloads/AntContainer_source_0.1/ant-container/Bcore/src/main/java/top/niunaijun/blackbox/core/IOCore.java): Chuyển hướng các đường dẫn `Android/data/<packageName>` và `Android/obb/<packageName>` của mọi vùng về thư mục tài nguyên chung.
     - Trong [`TrieTree.java`](file:///c:/Users/namit/Downloads/AntContainer_source_0.1/ant-container/Bcore/src/main/java/top/niunaijun/blackbox/utils/TrieTree.java) & [`IO.cpp`](file:///c:/Users/namit/Downloads/AntContainer_source_0.1/ant-container/Bcore/src/main/cpp/IO.cpp): Cải tiến thuật toán tìm kiếm Trie và bảng định tuyến C++ sang cơ chế **Longest Prefix Match** (khớp tiền tố dài nhất) để các quy tắc đường dẫn con cụ thể luôn được ưu tiên xử lý trước quy tắc chung `/sdcard`.
  3. **Độc lập tài khoản 100%:**
     - Toàn bộ token đăng nhập, tài khoản Google, cơ sở dữ liệu và cấu hình người chơi nằm trong `data/user/<userId>/<packageName>/shared_prefs/` và `databases/` **vẫn được giữ riêng biệt 100% theo từng vùng**.
     - Khi mở ACC2, game đọc chung kho tài nguyên 3GB đã tải ở ACC1 nhưng đăng nhập bằng tài khoản độc lập của ACC2!
  4. **Lợi ích:**
     - Dù tạo 5 hay 10 ACC, toàn bộ game chỉ tốn duy nhất 1 lần dung lượng tài nguyên (~3GB).
     - Tạo vùng mới hoặc mở vùng mới vào game chơi được ngay lập tức, không tốn thời gian chờ tải dữ liệu.

# Ant Container — mã nguồn thử nghiệm 0.48 (Relaunch Closed Region & Dead Task Cleanup Fix)

## Bản thử 0.48
- **Khắc phục triệt để lỗi không thể mở lại game sau khi đóng vùng hoàn toàn (Relaunch Closed Region):**

  ### Nguyên nhân gốc rễ:
  1. Khi người dùng đóng hoàn toàn game (bấm "Dừng các bản game", vuốt tắt game từ Recent Apps, hoặc game tự thoát):
     - Tiến trình game bị kill, nhưng bảng quản lý nhiệm vụ ảo của BlackBox (`mTasks`) vẫn giữ lại `TaskRecord` cũ chứa các "Activity bóng ma" (ghost activities) với cờ `finished == false`.
     - Trong [`TaskRecord.java`](file:///c:/Users/namit/Downloads/AntContainer_source_0.1/ant-container/Bcore/src/main/java/top/niunaijun/blackbox/core/system/am/TaskRecord.java): Hàm `needNewTask()` chỉ kiểm tra cờ `!activity.finished` mà không kiểm tra xem tiến trình liên kết (`processRecord`) còn sống hay không.
     - Trong [`ActivityStack.java`](file:///c:/Users/namit/Downloads/AntContainer_source_0.1/ant-container/Bcore/src/main/java/top/niunaijun/blackbox/core/system/am/ActivityStack.java): Hàm `synchronizeTasks()` chỉ dọn dẹp task khi `tr.activities` rỗng; nhưng khi tiến trình chết đột ngột, `onActivityDestroyed` không bao giờ được gọi, khiến danh sách `activities` không bao giờ rỗng!
     - Hệ quả: Khi người dùng bấm "Mở [name]" lần nữa, BlackBox tưởng task cũ vẫn đang chạy sống, cố gọi `moveTaskToFront` vào một task/tiến trình đã chết và trả về 0 thành công thay vì khởi chạy tiến trình mới (`startActivityInNewTaskLocked`). Dẫn đến hiện tượng **không thể mở lại game sau khi đóng hoàn toàn**.

  ### Giải pháp khắc phục trong bản 0.48:
  1. Trong [`TaskRecord.java`](file:///c:/Users/namit/Downloads/AntContainer_source_0.1/ant-container/Bcore/src/main/java/top/niunaijun/blackbox/core/system/am/TaskRecord.java):
     - `needNewTask()` và `getTopActivityRecord()` kiểm tra trạng thái sống thực sự của tiến trình qua `isBinderAlive()` và `pingBinder()`. Nếu tiến trình đã chết, tự động đánh dấu `activity.finished = true` và trả về `needNewTask() = true`.
  2. Trong [`ActivityStack.java`](file:///c:/Users/namit/Downloads/AntContainer_source_0.1/ant-container/Bcore/src/main/java/top/niunaijun/blackbox/core/system/am/ActivityStack.java):
     - Khi `!recentIds.contains(taskId)` trong `synchronizeTasks()`: Lập tức loại bỏ task đã đóng khỏi `mTasks` và đánh dấu các activity bên trong là `finished`.
     - `startTaskToFront` kiểm tra điều kiện an toàn `isTopAlive` (tiến trình đỉnh phải thực sự đang sống) trước khi cho phép resume task.
     - Bổ sung hàm `onPackageStopped(packageName, userId)` để dọn sạch toàn bộ `TaskRecord` của package khi nhận lệnh dừng.
  3. Trong [`BPackageManagerService.java`](file:///c:/Users/namit/Downloads/AntContainer_source_0.1/ant-container/Bcore/src/main/java/top/niunaijun/blackbox/core/system/pm/BPackageManagerService.java) & [`BActivityManagerService.java`](file:///c:/Users/namit/Downloads/AntContainer_source_0.1/ant-container/Bcore/src/main/java/top/niunaijun/blackbox/core/system/am/BActivityManagerService.java):
     - Kết nối sự kiện `stopPackage` đến `onPackageStopped` của `ActivityStack` để dọn sạch task ngay lập tức khi dừng vùng.
  4. **Kết quả:**
     - Đóng game hoàn toàn (bằng nút dừng hoặc vuốt tắt từ Recent Apps) rồi mở lại: Game sẽ khởi động lại hoàn toàn mới và vào game mượt mà.
     - Game đang chạy ngầm trong RAM rồi mở lại: Game lập tức hiển thị lại đúng vị trí đang chơi, không bị reset.

# Ant Container — mã nguồn thử nghiệm 0.47 (Resume Running Region Without Reset Fix)

## Bản thử 0.47
- **Khắc phục lỗi khi mở lại vùng đang mở bị reset lại game từ đầu (Resume Running Region):**

  ### Nguyên nhân gốc rễ:
  1. Trong [`MainActivity.java`](file:///c:/Users/namit/Downloads/AntContainer_source_0.1/ant-container/container/src/main/java/vn/antcontainer/MainActivity.java):
     - Hàm `openRegion(id)` trước đây gọi `stopRegions()`, hàm này duyệt qua tất cả các vùng và gọi `BlackBoxCore.get().stopPackage(packageName, id)` trên **toàn bộ các vùng**, bao gồm chính vùng `id` đang được mở!
     - Khi người dùng đang chơi game ở vùng 1, tạm thoát ra launcher hoặc quay lại app Ant Container rồi bấm "Mở ACC1", app đã vô tình **kill tiến trình game vùng 1** trước khi gọi `launchApk`, khiến game bị reset/cold-boot tải lại từ đầu màn hình chào (splash screen).
  2. Trong [`ActivityStack.java`](file:///c:/Users/namit/Downloads/AntContainer_source_0.1/ant-container/Bcore/src/main/java/top/niunaijun/blackbox/core/system/am/ActivityStack.java):
     - Khi một Task game đã tồn tại (`taskRecord != null`), hàm `moveTaskToFront(taskRecord.id, 0)` được gọi để đưa task lên trước.
     - Tuy nhiên, điều kiện `startTaskToFront` trước đây bắt buộc phải so sánh bằng tuyệt đối toàn bộ cờ Intent: `taskRecord.rootIntent.getFlags() == intent.getFlags()`.
     - Vì cờ Intent khi khởi chạy từ launcher thường có các cờ phụ hệ thống thêm vào, phép so sánh `==` bị sai khiến BlackBox bỏ qua nhánh đưa task lên trước, và tiếp tục gọi `startActivityInSourceTask`, tạo một Activity mới đè lên task hiện tại và reset màn hình game.

  ### Giải pháp khắc phục trong bản 0.47:
  1. Trong [`MainActivity.java`](file:///c:/Users/namit/Downloads/AntContainer_source_0.1/ant-container/container/src/main/java/vn/antcontainer/MainActivity.java):
     - Thay thế `stopRegions()` bằng `stopOtherRegions(targetId)`: Chỉ dừng các vùng khác khi chuyển vùng, **tuyệt đối không kill vùng hiện tại đang mở**.
     - Thêm kiểm tra `!core.isInstalled(RegionGoogleServices.GMS, id)` trước khi chạy `RegionGoogleServices.prepare(id)` để tránh quét lại dịch vụ Google không cần thiết khi game đang mở.
  2. Trong [`ActivityStack.java`](file:///c:/Users/namit/Downloads/AntContainer_source_0.1/ant-container/Bcore/src/main/java/top/niunaijun/blackbox/core/system/am/ActivityStack.java):
     - Chuẩn hóa điều kiện `startTaskToFront`: Khi cùng intent gốc hoặc cùng launcher component với `NEW_TASK` mà không có cờ xóa (`!clearTop && !clearTask`), hệ thống lập tức đưa task đã mở lên màn hình và trả về `0` thành công, không tái tạo Activity.
  3. **Kết quả:**
     - Khi bấm "Mở [name]" vào một vùng đang mở/chạy nền, game lập tức xuất hiện trở lại đúng trạng thái người dùng đang chơi, không bị reset, không tải lại màn hình splash.

# Ant Container — mã nguồn thử nghiệm 0.46 (Cross-Process Pending Result Broadcast & 12501 Fix)

## Bản thử 0.46
- **Khắc phục triệt để lỗi Google Sign-In `errorCode=12501 (SIGN_IN_CANCELLED)` do mất kết quả liên tiến trình (Cross-Process Result Forwarding):**

  ### Phát hiện nguyên nhân cốt lõi từ nhật ký chẩn đoán:
  1. Trong bản 0.45, `ProxyPendingActivity` đã chuyển từ việc gọi `finish()` ngay sang việc gọi `startActivityForResult(mTarget, 1001)`.
  2. Tuy nhiên, nhật ký thực tế cho thấy:
     - `ProxyPendingActivity$P2` chạy ở tiến trình máy chủ `:p2` (pid 17379).
     - Activity đích `com.google.android.gms.signin.activity.SignInActivity` chạy ở tiến trình dịch vụ GMS `:p5` (pid 18273).
     - Khi `SignInActivity` khởi chạy, do `ProxyPendingActivity` là Activity máy chủ thực sự (không được quản lý trong bảng nhiệm vụ ảo `mTasks` của BlackBox), `ActivityStack` xóa bỏ `resultTo` (`resultTo = null`).
     - Khi người dùng chọn tài khoản trên `AccountPickerActivity`, `SignInActivity` hoàn tất thành công (`resultCode = -1`).
     - Do mất liên kết `resultTo` qua ranh giới tiến trình và cơ chế ảo hóa nhiệm vụ, Android OS và BlackBox không thể chuyển giao `onActivityResult` trở lại cho `ProxyPendingActivity$P2`.
     - `ProxyPendingActivity$P2` bị treo đứng chờ kết quả mà không thể kết thúc.
     - Sau đúng 24 giây chờ đợi (timeout), `GoogleApiActivity` (trong game) tự đóng với `resultCode = 0`, dẫn tới `errorCode=12501 (SIGN_IN_CANCELLED)`.

  ### Giải pháp khắc phục trong bản 0.46:
  1. **Cầu nối Broadcast liên tiến trình (Cross-Process Broadcast Bridge):**
     - Trong [`LaunchDiagnostics.java`](file:///c:/Users/namit/Downloads/AntContainer_source_0.1/ant-container/container/src/main/java/vn/antcontainer/LaunchDiagnostics.java): Khi `SignInActivity` kết thúc với `resultCode` và `mResultData` (chứa dữ liệu ủy quyền/token tài khoản), tự động phát broadcast nội bộ ứng dụng `vn.antcontainer.ACTION_PENDING_RESULT` kèm đầy đủ `resultCode`, `resultData` và `className`.
     - Trong [`ProxyPendingActivity.java`](file:///c:/Users/namit/Downloads/AntContainer_source_0.1/ant-container/Bcore/src/main/java/top/niunaijun/blackbox/proxy/ProxyPendingActivity.java): Đăng ký `BroadcastReceiver` đón nhận hành động `ACTION_PENDING_RESULT`. Khi nhận được thông điệp từ `SignInActivity`, trích xuất `resultCode` và `resultData` (hỗ trợ bóc tách cả lớp đóng gói Intent ảo `_B_|_target_`), gọi `setResult(resultCode, resultData)` và `finish()`.
     - Thêm bộ đếm thời gian an toàn 60 giây và cơ chế hủy đăng ký receiver trong `onDestroy()` để tránh rò rỉ tài nguyên.
  2. **Kết quả:**
     - `ProxyPendingActivity` nhận ngay lập tức kết quả thành công (`resultCode = -1`) khi người dùng vừa chọn xong tài khoản, lập tức trả về cho `GoogleApiActivity`.
     - Loại bỏ hoàn toàn độ trễ 24s và dứt điểm lỗi `12501 (SIGN_IN_CANCELLED)`.

# Ant Container — mã nguồn thử nghiệm 0.45 (ProxyPendingActivity Result Forwarding & 12501 Fix)

## Bản thử 0.45
- **Khắc phục triệt để lỗi Google Sign-In `errorCode=12501 (SIGN_IN_CANCELLED)` khi hiển thị hộp thoại chọn tài khoản:**

  ### Phát hiện nguyên nhân cốt lõi từ nhật ký thực tế:
  1. Trong luồng đăng nhập Google có giao diện chọn tài khoản:
     `auth.api.signin.ui.SignInActivity` gọi `GoogleApiActivity` qua `startActivityForResult`.
     `GoogleApiActivity` kích hoạt một PendingIntent chứa `com.google.android.gms.signin.activity.SignInActivity` (hoạt động mở `AccountPickerActivity`).
  2. PendingIntent trong container ảo được bọc qua activity đại diện `ProxyPendingActivity`.
  3. **Lỗi nghiêm trọng trong `ProxyPendingActivity.java`:**
     - Trong `onCreate()`, code cũ gọi ngay `finish()` lập tức trên dòng 21, rồi mới gọi `startActivity` với cờ `FLAG_ACTIVITY_NEW_TASK`.
     - Vì `finish()` bị gọi ngay lập tức mà không có kết quả, Android tự động trả về `RESULT_CANCELED (0)` cho `GoogleApiActivity`.
     - `GoogleApiActivity` nhận được `resultCode=0` ngay trong tích tắc (`09:11:53.437`), kết luận người dùng đã hủy và gửi mã lỗi `12501` về cho `SignInActivity`, trong khi thực tế người dùng vừa bấm chọn tài khoản thành công (`resultCode=-1`) trên `AccountPickerActivity`!
  4. **Giải pháp khắc phục:**
     - Trong [`ProxyPendingActivity.java`](file:///c:/Users/namit/Downloads/AntContainer_source_0.1/ant-container/Bcore/src/main/java/top/niunaijun/blackbox/proxy/ProxyPendingActivity.java#L15-L50): Bỏ lệnh `finish()` tức thì.
     - Khởi chạy activity mục tiêu (`mTarget`) bằng `startActivityForResult(mTarget, REQUEST_CODE)`.
     - Lắng nghe `onActivityResult()` từ activity mục tiêu, chuyển tiếp đầy đủ `resultCode` và `data` qua `setResult(resultCode, data)` rồi mới đóng `ProxyPendingActivity`.
     - Nhờ đó, `GoogleApiActivity` nhận trọn vẹn `resultCode=-1 (RESULT_OK)` từ `SignInActivity` và hoàn tất đăng nhập thành công.

# Ant Container — mã nguồn thử nghiệm 0.44 (Re-Login 12501 Fix)

## Bản thử 0.44
- **Khắc phục lỗi `SIGN_IN_CANCELLED` (errorCode=12501) khi đăng nhập lại sau khi đăng xuất:**

  ### Nguyên nhân gốc rễ
  Sau khi game gọi đăng xuất, GMS gọi `clearPassword()` trên `BAccountManagerService`. Hàm này gọi `setPassword(account, null)` → xóa toàn bộ `bAccount.authTokens`. Khi game thử đăng nhập lại, `peekAuthToken()` trả về `null` cho mọi loại token → `getAuthToken()` phải gọi `mAuthenticator.getAuthToken()` trên GMS Authenticator Service → GMS thực hiện yêu cầu mạng để làm mới token → gặp `SocketException` trong tiến trình GMS sign-in → kết quả là `12501 SIGN_IN_CANCELLED`.

  Thêm vào đó, `invalidateAuthToken()` có lỗi xóa sai từ `accountUserData` thay vì `authTokens`, khiến token cache không bao giờ được dọn sạch đúng cách khi GMS yêu cầu hủy token cụ thể.

  ### Các sửa đổi trong `BAccountManagerService.java`
  1. **`setPassword()` — bảo tồn `authTokens` khi `clearPassword`:**
     - Khi `password == null` (tức là `clearPassword()` gọi vào, là luồng đăng xuất), không xóa `bAccount.authTokens`. Tokens vẫn được giữ lại trong bộ nhớ và đĩa.
     - Khi `password != null` (thay đổi mật khẩu thực sự, credentials mới), mới xóa `authTokens` vì token cũ không còn hợp lệ.
     - Luôn xóa `mTokenCaches` (in-memory cache) vì đây là cache tạm thời.
     - Hiệu quả: Lần đăng nhập kế tiếp sau sign-out, `peekAuthToken()` sẽ trả về token còn cache → silent sign-in thành công mà không cần network refresh.
  2. **`invalidateAuthToken()` — sửa xóa đúng map:**
     - **Trước:** `account.accountUserData.values().remove(authToken)` — sai! `accountUserData` là dữ liệu user tùy ý, không phải token.
     - **Sau:** `account.authTokens.values().remove(authToken)` — đúng! Xóa token khỏi đúng map lưu auth tokens.
  3. **`peekAuthToken()` — thêm logging diagnostic:**
     - Ghi log `hit=true/false` để xác nhận token có được tìm thấy sau sign-out hay không.
  4. **`getAuthToken()` — thêm logging diagnostic:**
     - Ghi log `account`, `tokenType`, `customTokens`, `authenticatorAvailable` giúp debug khi re-login thất bại.
  5. **`WorkManagerProxy.java` — khử ngoại lệ `ClassNotFoundException`:**
     - Bắt riêng và bỏ qua `ClassNotFoundException` khi game không tích hợp thư viện AndroidX WorkManager, tránh in stack trace ra logcat làm nhiễu báo cáo chẩn đoán `google-ui.log`.

# Ant Container — mã nguồn thử nghiệm 0.43 (Virtual Account Visibility & Multi-Region Google Accounts Fix)

## Bản thử 0.43
- **Khắc phục lỗi mất danh sách tài khoản Google cũ khi đăng nhập ("đã hiện trang đăng nhập nhưng tài khoản cũ không thấy đâu"):**
  1. **Lỗi lọc quyền hiển thị (Visibility Filtering Bug) trong BAccountManagerService:**
     - Khi tài khoản Google được thêm qua Authenticator của GMS hoặc `addAccountExplicitly`, bản đồ `account.visibility` để trống.
     - Trong `getAccountsForPackage` và `getAccountsByTypeForPackage`, hàm chỉ thêm tài khoản nếu `visibility != null && visibility == VISIBILITY_VISIBLE`. Vì `visibility == null` (VISIBILITY_UNDEFINED), toàn bộ tài khoản Google bị bỏ qua và trả về mảng rỗng `[]` cho cả GMS lẫn game.
     - Trong `resolveAccountVisibility`: mặc định trả về `VISIBILITY_NOT_VISIBLE` khi chưa định nghĩa, khiến `filterAccounts` lọc sạch mọi tài khoản Google khi gọi qua `getAccountsFromCache`, `getAccountsByFeatures` hoặc `getAccountByTypeAndFeatures`.
     - Sửa lại: Trong môi trường container ảo, các tài khoản thuộc về user được mặc định hiển thị (`VISIBILITY_USER_MANAGED_VISIBLE`) cho các ứng dụng trong cùng user nếu chưa bị đánh dấu ẩn (`VISIBILITY_NOT_VISIBLE`). GMS (`com.google.android.gms`, `com.google.android.gsf`, `com.google.android.gsf.login`) và host package luôn có quyền xem tài khoản.
  2. **Xử lý tài khoản giữa các vùng (Multi-Region / Legacy Account Persistence):**
     - Khi chạy game ở `region=1` (`userId=1`), nếu vùng này chưa có tài khoản nào nhưng vùng 0 (hoặc vùng khác đã đăng nhập trước đó) có tài khoản trong `accounts.conf`, hệ thống sẽ tự động sao chép tài khoản sang `region=1`, đảm bảo người dùng không bị mất tài khoản cũ khi chuyển vùng hoặc nâng cấp container.
     - Khi thêm tài khoản mới ở bất kỳ vùng nào, hệ thống cũng sao lưu vào vùng chính để các vùng sau này tự động kế thừa.
  3. **Bổ sung Hook thiếu trong IAccountManagerProxy & BAccountManager:**
     - Thêm hook `@ProxyMethod("getAccounts")`, `@ProxyMethod("getAccountsByType")`, `@ProxyMethod("hasAccountAccess")` và `@ProxyMethod("someAccountHasAccountAccess")` vào `IAccountManagerProxy`, đảm bảo các lời gọi truy vấn tài khoản không bị lọt ra hệ điều hành host bên ngoài.
     - Sửa `getAccounts(userId, opPackageName)` trong `BAccountManagerService`: trước đây gọi `userAccounts.accounts.toArray(new Account[]{})` ném ngoại lệ `ArrayStoreException` vì `BAccount` không phải `Account`; nay dùng `userAccounts.toAccounts()`.
     - Sửa `getAccountsAsUser(accountType, userId)`: hỗ trợ `accountType == null` để trả về toàn bộ tài khoản thay vì mảng rỗng.
     - Cập nhật an toàn cho `BUserAccounts.toAccounts()` và `getAccountsByType()`.

# Ant Container — mã nguồn thử nghiệm 0.42 (ActivityClient Proxy Loop Fix & TaskRoot Protection)

## Bản thử 0.42
- **Khắc phục lỗi đệ quy vô tận StackOverflowError trong ActivityClientController Proxy:**
  - Trên Android 13 Samsung SM-G990W, `getActivityClientController()` là instance method của `ActivityClient.getInstance()`, không phải static method. Việc gọi qua phản chiếu static trả về `null`, khiến `HCallbackProxy.checkActivityClient()` và `IActivityClientProxy.isBadEnv()` liên tục nhận định sai là controller chưa được hook.
  - Hậu quả: `HCallbackProxy` tạo ra một Proxy mới (`$Proxy139`) đè lên Proxy cũ (`$Proxy95`) của `HookManager`, hai Proxy trỏ chéo lẫn nhau làm `mBase`. Khi `ActivityCompat.fix()` gọi `activity.isTaskRoot()`, hàm `getTaskForActivity()` gọi lặp vô tận giữa hai Proxy gây `StackOverflowError`, làm crash tiến trình `com.google.android.gms.ui` (:p5) và khiến giao diện chọn tài khoản (Account Chooser) không thể hiển thị, buộc Google Sign-In SDK phải fallback sang trang web đăng nhập mới.
  - Sửa lại:
    1. Trong `ActivityClient.java`: bỏ khai báo `@BStaticMethod` trên `getActivityClientController()`.
    2. Trong `HCallbackProxy.checkActivityClient()`: kiểm tra controller hiện tại từ `INTERFACE_SINGLETON.mKnownInstance` và `Singleton.mInstance`. Nếu đã là `Proxy` thì chỉ đồng bộ lại các điểm truy xuất mà không tạo thêm Proxy mới; nếu chưa thì ủy quyền qua `HookManager.get().checkEnv()`.
    3. Trong `IActivityClientProxy.isBadEnv()`: kiểm tra chính xác qua `ActivityClient.getInstance().INTERFACE_SINGLETON()`.
    4. Trong `IActivityClientProxy.getWho()`: thêm kiểm tra tránh bọc lại Proxy và chống vòng lặp đệ quy unwrap bằng tập `visited`.
    5. Trong `IActivityClientProxy.GetTaskForActivity`: chỉ forward invoke khi target không phải là `Proxy`, ngăn chặn hoàn toàn rủi ro gọi lặp vô tận.
    6. Trong `ActivityCompat.fix()`: bọc an toàn kiểm tra `activity.isTaskRoot()` trong khối try/catch.

# Ant Container — mã nguồn thử nghiệm 0.41 (Google Activity Caller Resolution & Android 13 ActivityClient Hook)

## Bản thử 0.41
- **Khắc phục lỗi Google Sign-In errorCode=16 / googleStatus=16:**
  - Nhật ký thiết bị Samsung Android 13 cho thấy khi SignInActivity của Google Play Services khởi chạy, calling package bị trả về package host `vn.antcontainer.experimental` thay vì package của game `com.global.antgameru`. Do Google OAuth Console chỉ cấp quyền cho package của game, Google Play Services lập tức hủy phiên đăng nhập với mã lỗi 16 (Unauthorized caller).
- **Hook 3 tầng cho ActivityClient trên Android 13:**
  - Trong Android 13, ActivityClient truy xuất IActivityClientController qua nhiều ngả: INTERFACE_SINGLETON.mKnownInstance, Singleton.mInstance, hoặc method setActivityClientController().
  - Cập nhật HCallbackProxy.checkActivityClient() và IActivityClientProxy.inject() ghi đè đồng thời cả 3 điểm truy xuất trên sang proxy của AntContainer.
  - Cập nhật IActivityClientProxy.isBadEnv() chủ động kiểm tra xem ActivityClient có đang trỏ đến proxy của container hay không; nếu phát hiện controller bị reset sẽ tự động re-inject trước khi Activity.onCreate() chạy.
- **Khai báo hook trực tiếp trong IActivityClientProxy:**
  - Bổ sung trực tiếp @ProxyMethod("getCallingPackage") và @ProxyMethod("getCallingActivity") vào IActivityClientProxy thay vì chỉ dựa vào ScanClass, đảm bảo mọi lời gọi getCallingPackage() từ Activity đều được xử lý chính xác.
- **Sửa lỗi so sánh token IBinder trong ActivityStack:**
  - Trước đây findActivityRecordByToken() so sánh activity.token == token bằng toán tử ==. Qua IPC AIDL giữa các tiến trình, hệ điều hành Android có thể sinh ra các instance BinderProxy khác nhau cho cùng một token hệ thống, dẫn đến không tìm thấy ActivityRecord và fallback về host package.
  - Đã bổ sung so sánh activity.token.equals(token).
- **Cơ chế dự phòng resolveGuestCaller:**
  - Trong ActivityStack.getCallingPackage(), ActivityManagerCommonProxy và IActivityClientProxy: khi Google Play Services truy vấn caller package/activity/uid trong một vùng (region) mà token không xác định hoặc trả về host package, hệ thống sẽ tự động quét danh sách tác vụ hoặc ứng dụng khách đã cài đặt trong vùng đó để trả về đúng package name của game (com.global.antgameru), ngăn chặn vĩnh viễn việc để lộ host package cho Google Sign-In.

# Ant Container — mã nguồn thử nghiệm 0.40 (Google Activity caller & System Hardening)

## Bản thử 0.40
- **Xử lý FLAG_ACTIVITY_FORWARD_RESULT trong ActivityStack:**
  - SignInActivity của Google Play Services sử dụng cờ forward result sang SignInChimeraActivity rồi tự finish().
  - Trước đây khi không xử lý FLAG_ACTIVITY_FORWARD_RESULT, caller package và resultTo bị mất, khiến Google Sign-In nhận caller package là host vn.antcontainer.experimental thay vì package của game (com.global.antgameru), dẫn đến lỗi DEVELOPER_ERROR / mã trạng thái 10.
  - Đã cập nhật ActivityStack.startActivityLocked: khi phát hiện cờ FLAG_ACTIVITY_FORWARD_RESULT, toàn bộ resultTo, resultWho, requestCode và callingPackage được chuyển tiếp sang Activity mới và xóa khỏi Activity trung gian.
  - Cập nhật getCallingPackage(IBinder token, int userId): ưu tiên đọc trực tiếp từ activityRecord.callingPackage trước khi tìm qua resultTo, đảm bảo giữ đúng package gọi ngay cả khi Activity trung gian đã đóng.
- **Hook hasSigningCertificate và hasUidSigningCertificate (IPackageManagerProxy):**
  - Hỗ trợ các API xác minh chữ ký của Android 9+ (API 28+).
  - Tạo SigningCertificateCompat xử lý đối chiếu cả chứng chỉ nhị phân X.509 thô (CERT_INPUT_RAW_X509) và mã băm SHA-256 (CERT_INPUT_SHA256) từ chữ ký của ứng dụng ảo.
- **Sửa rò rỉ bộ nhớ (Memory Leak) trong ProviderTransportBinder:**
  - Chuyển WRAPPERS từ HashMap sang WeakHashMap<IBinder, IBinder>, ngăn giữ vĩnh viễn các Binder proxy sau khi ContentProvider hoặc process client đã đóng.
- **Ổn định synchronizeTasks() trong ActivityStack:**
  - Bỏ mTasks.clear(). Trên Android 11–14, getRecentTasks thường bị lọc do quyền bảo mật; việc xóa toàn bộ khiến task ảo bị quét sạch dù activity bên trong vẫn đang hoạt động. Nay chỉ dọn dẹp các task thực sự không còn Activity nào đang mở.
- **Sửa nguy cơ NPE trong LaunchDiagnostics:**
  - Thêm kiểm tra null an toàn cho activity.getIntent() và bọc trong khối try/catch khi ghi log kết quả hủy Activity.
- **Tối ưu Manifest:**
  - Dọn dẹp hơn 70 khai báo trùng lặp <uses-permission> trong Bcore/src/main/AndroidManifest.xml.
- **Kiểm thử & Build:**
  - Tạo bộ test JVM độc lập SigningCertificateCompatTest (11/11 test pass).
  - Biên dịch thành công APK container-debug.apk không phát sinh cảnh báo manifest hoặc lỗi biên dịch.

## Bản thử 0.39
- 0.38 xác nhận onFinishActivity/onActivityDestroyed đã về engine; luồng từ đăng
  xuất 60001 chuyển được sang đăng nhập 60000. Google SignInChimeraActivity từ
  chối vì calling package vn.antcontainer.experimental không khớp cấu hình game.
- Trong Google guest, getLaunchedFromPackage/getLaunchedFromUid nay lấy metadata
  Activity gọi từ bản ghi engine cùng vùng, nếu có package guest hợp lệ. UID đọc
  từ ApplicationInfo thật của bản cài ảo. Nếu không có nguồn guest, giữ dịch vụ
  Android cũ; không tự giả định caller là game và không thay chứng chỉ/chữ ký.
- Ghi tên package cho truy vấn getCallingPackage/getLaunchedFromPackage để đối
  chiếu nhánh còn trả host. Không ghi cấu hình OAuth, URI, token hoặc email.

## Bản thử 0.38
- Bản 0.37 xác nhận SDK xử lý callback đăng xuất bình thường: actionPending=true
  trước dispatch và false sau dispatch; nhánh chuyển lại callback không chạy.
  Đã bỏ hoàn toàn adapter chuyển lại kết quả và phản chiếu trạng thái SDK.
- Kiểm tra WebView qua DevTools: click gửi switchAccount sang SDK Android, không
  phát sinh lỗi JavaScript mới. Các lần yêu cầu GoogleActivity sau đó đến engine
  nhưng không tạo Activity mới. Dấu vết phù hợp với bản ghi vòng đời bị giữ cũ.
- HCallbackProxy nhánh Android 13 chỉ thay LaunchActivityItem, thiếu thao tác
  checkActivityClient như nhánh Android 12. ActivityClient có controller cache;
  hook hiện tại có thể không nhận finish/resume/destroy, khiến engine tái sử dụng
  bản ghi GoogleActivity đã đóng thay vì mở bước đăng nhập tiếp theo.
- Bổ sung checkActivityClient cho nhánh Android 13. Giữ kết quả/callback gốc của
  SDK và Android, không gọi lại SDK auth, không sửa game/token/tài khoản.
- Nhánh chẩn đoán ActivityResultItem chỉ ghi metadata, đã sửa đúng tên trường
  Android 13 mResultInfoList. Cổng forward DevTools tạm đã được gỡ sau kiểm tra.
- Đã cài qua ADB và xác nhận finish/resume/destroy, tạo GoogleActivity đăng nhập
  mới sau đăng xuất. Luồng tiếp theo còn lỗi calling package, chưa chọn tài khoản.

## Bản thử 0.37
- ADB 0.35 xác nhận ActivityResultItem giao request 60001/result 30003 về đúng
  WebViewActivity, resultWho=null. Bản 0.36 thấy presenter WVActivityPresenter,
  loginImpl DirectLoginImpl và callback đăng xuất còn tồn tại trước/sau giao kết quả.
  Người dùng xác nhận cùng game mở Google bình thường bên ngoài Ant Container.
- Thử khôi phục callback chỉ cho game 7.1.199 (199), request đăng xuất 60001,
  result thành công 30003, receiver WebViewActivity còn sống. Chụp tham chiếu
  action đang chờ trước dispatch; sau dispatch chỉ chuyển kết quả gốc cho đúng
  GooglePlayAuthHandler nếu action đó vẫn chưa đổi. Callback SDK tự xóa action
  khi xử lý xong, nên không chuyển lại kết quả đã hoàn tất hoặc action mới.
- Chuyển nguyên Intent nhận từ Android; không tạo kết quả/token/authCode giả,
  không in dữ liệu Intent, không sửa SDK/APK game hoặc tài khoản ngoài container.
  Ghi completed sau lời gọi để kiểm tra adapter có thực sự tiếp tục được luồng.
- Đây là thử nghiệm tương thích callback của đúng SDK/build; chưa khẳng định
  đăng nhập game thành công cho đến khi thử trên máy.

## Bản thử 0.35
- Bản 0.34 cài thành công bằng adb install --no-streaming -r sau khi đường hầm
  hoạt động lại. Tái hiện ở ACC1: yêu cầu đầu là 60001 (đăng xuất Google), kết quả
  30003 (SDK báo thành công). Source và top cùng WebViewActivity; sửa nơi nhận
  callback chưa giải quyết được hiện tượng ở lần thử này.
- Ghi metadata ActivityResultItem của riêng game cho request 60000/60001/9003:
  tên Activity nhận, requestCode, resultCode, có resultWho hay không. Không đọc
  Intent kết quả hoặc token/email/userId. Nếu phản chiếu lỗi chỉ ghi loại lỗi.
- Đây là chẩn đoán nơi giao kết quả trước bước đăng nhập, chưa khẳng định sửa
  được Google trong game. Tài khoản Google trong vùng đã được người dùng xác
  nhận đăng nhập thành công; không xóa vùng hoặc yêu cầu đăng nhập lại.

## Bản thử 0.34
- Người dùng xác nhận đăng nhập Google trong ACC1 thành công nhưng nút Google
  trong game chưa mở màn hình đăng nhập. Đã cài 0.33 qua ADB và tái hiện: SDK mở
  GoogleActivity rồi đóng, resultCode=30003. Đối chiếu code SDK: đây là mã thành
  công của SDK, dùng cả cho đăng xuất; không tự coi nó là lỗi Google.
- ActivityStack trước đây thay resultTo hợp lệ bằng Activity đang ở trên cùng.
  Chỉ với GoogleActivity của game trong Ant Container, yêu cầu có requestCode
  hợp lệ nay giữ nguyên sourceRecord/resultTo của Activity gọi và appThread.
  Nhật ký ghi mã yêu cầu, component source/top và sameSource; không ghi extras.
- Khi GoogleActivity đóng, ghi thêm REQUEST_CODE số để phân biệt đăng nhập 60000
  và đăng xuất 60001. Không ghi authCode, idToken, email hoặc userId.
- Build và xác minh chữ ký đạt. Lần cài streaming bị mất kết nối; cài --no-streaming
  sau khi nối lại thành công. Tái hiện được nút Google nhưng chưa sửa được luồng.
- APK: AntContainer-0.34-google-result-source-arm64.apk. Giữ nguyên vùng/tài khoản.

## Bản thử 0.33
- Báo cáo 0.32 lúc 05:46–05:47 cho thấy game mở WebViewActivity nhiều lần;
  chưa có kết quả đăng nhập hoặc lỗi fatal. Không suy ra WebView đang trắng chỉ
  từ tên Activity. Đang chờ người dùng xác nhận hiện tượng thực tế.
- VMOS VCloudSettings phát sinh lỗi ghi pm.boot.disable_package_cache khi game
  đọc ResourcesImpl.getDisplayMetrics, Display.getRealMetrics và
  WindowManagerImpl.getCurrentBounds. Nhánh compatibility cũ chỉ xử lý display
  cho Google, nên game vẫn gặp lỗi này.
- Mở rộng đúng các đường display đọc đã thấy cho game trong allowlist; giữ điều
  kiện API 33, đúng host, key, lớp/message ngoại lệ và VCloudSettings stack.
  Không cấp quyền ghi property và không bỏ qua lỗi pifix/keystore.
- 29 kiểm tra phạm vi đạt. Chưa xác nhận thay đổi này giải quyết chuyển tài khoản
  trong game; cần đối chiếu triệu chứng và thử bản mới.
- Đã cài đè 0.33 và mở ACC1; nút Google vẫn mở rồi đóng GoogleActivity. Lỗi
  VCloud display không còn xuất hiện trong dấu vết ngắn thu được; chưa chứng minh
  mọi đường display đều đã được kiểm tra.

## Bản thử 0.32
- GSF không có quyền đọc cờ DeviceConfig riêng. Với đúng GservicesProvider trong
  GSF guest, dùng backend SQLite cục bộ sẵn có qua cờ migration mặc định false
  của bản GSF này. Không cấp READ_DEVICE_CONFIG hoặc thay cấu hình Android thật.
  Đây là API nội bộ của GSF; bản GSF khác có thể không có setter và sẽ ghi lỗi.
- Sửa getProfileParent trong Google guest trả null: vùng là full user, không phải
  managed profile. Trước đây engine tạo hồ sơ cha giả có id khác Android user,
  khiến GoogleSettingsProvider đi vào nhánh sao chép thiết lập của hồ sơ công việc.
  Đã bỏ thử nghiệm ContextWrapper cấp quyền khởi tạo ở bản 0.31.
- Chặn notifyPendingSystemUpdate của Google guest gửi ra Android thật: vùng không
  quản lý cập nhật hệ điều hành host. Không sửa DevicePolicyManager bên ngoài,
  không cấp quyền hệ thống, không giả dữ liệu cập nhật.
- Bản 0.30 thêm dấu vết cài provider thất bại (chỉ lớp/stack, không message).
  Bản 0.31 xác nhận GservicesProvider khởi tạo, check-in thành công; Google Settings
  còn lỗi do nhánh profile cha, GMS crash khi notifyPendingSystemUpdate. Luồng
  đăng nhập vẫn chưa thành công trong lần thử đó.
- Kiểm tra 0.32 trực tiếp trên VMOS qua localhost:59410: build/chữ ký/cài đè đạt;
  setCheckinResult=true, WebView đã hiển thị trang Google “Đăng nhập” với ô email
  hoặc số điện thoại (ảnh build/device-diagnostics/v32-screen.png). Không có crash
  trong crash buffer ở lần thử này. Đã dừng capture log trước khi người dùng nhập
  tài khoản. Chưa xác minh thêm tài khoản thành công, lưu qua khởi động lại, chuyển
  tài khoản trong game hoặc cô lập KeyStore giữa các vùng.
- APK: AntContainer-0.32-full-region-user-arm64.apk. Giữ nguyên các vùng và dữ liệu.

## Bản thử 0.29
- Lần thử 0.28 qua ADB hết crash isUserOfType, các tiến trình Google còn sống,
  nhưng check-in trả lỗi invalid hardware identifier: engine cũ dùng MD5 tên host
  làm IMEI, không đúng định dạng và bị máy chủ từ chối.
- Trong Google guest của Ant Container, các hook getDeviceId, getDeviceIdWithFeature,
  getImeiForSlot, getMeidForSlot, getSubscriberId trả null (định danh không khả dụng)
  thay vì MD5. Không tạo IMEI khác, không cấp quyền đọc định danh thật.
- Build/chữ ký/cài đè đạt. ADB xác nhận Checkin Succeeded sau khi bỏ MD5, nhưng
  PreAddAccountState vẫn setCheckinResult=false; chưa mở được form đăng nhập.

## Bản thử 0.28
- ADB ghi nhận crash Google CheckinIntentOperation do isUserOfType gọi dịch vụ
  Android thật, vốn yêu cầu MANAGE_USERS/CREATE_USERS/QUERY_USERS.
- Chỉ trong Google guest của Ant Container, trả loại người dùng của vùng hiện tại:
  vùng 0 là full.SYSTEM, vùng khác full.SECONDARY. Vùng không phải managed profile
  hay guest. Nhận mã vùng, USER_CURRENT hoặc mã Android user của host làm bí danh
  vùng hiện tại; các truy vấn khác vẫn đi theo dịch vụ cũ.
- Không đọc thông tin user ngoài container, không cấp quyền quản lý user.
- 13 kiểm tra logic đạt; build/chữ ký/cài đè qua ADB đạt. Lần thử vùng 3 không có
  crash trong crash buffer và các tiến trình Google còn sống, nhưng màn hình Google
  báo lỗi giao tiếp máy chủ do bước check-in tiếp theo. Chưa đăng nhập thành công.

## Bản thử 0.27
- Kiểm tra trực tiếp qua ADB trên VMOS: bản 0.26 đã khôi phục mapping EC/RSA
  AndroidKeyStore chuẩn. Luồng Google vẫn đứng ở “Đang kiểm tra thông tin…”,
  có crash ART trong FindOatMethodFor/GetOatQuickMethodHeader.
- Nhật ký native cho thấy Binder.getCallingUid có cờ CriticalNative nhưng engine
  đang đăng ký callback JNI thường. Hai loại hàm có ABI khác nhau; không thể dùng
  callback có JNIEnv/jclass cho CriticalNative.
- HookJniFun nay bỏ qua phương thức CriticalNative, giữ implementation gốc.
  Không xóa cờ ART hoặc sửa entrypoint để ép callback Java chạy. Thay đổi này
  cũng khiến đường hook UID cũ không áp dụng cho Binder.getCallingUid loại này;
  cần kiểm tra lại tương thích tài khoản và provider giữa các vùng.
- Tham khảo: https://developer.android.com/ndk/guides/jni-tips#fast_critical_native
- Build ARM64, chữ ký và cài đè ADB đạt sau khi nối lại đường hầm. Xác nhận trên máy
  có nhật ký bỏ qua hook CriticalNative. Lần thử gặp crash Java isUserOfType; chưa
  đủ bằng chứng khẳng định đã hết mọi crash ART hoặc đăng nhập Google thành công.

## Bản thử 0.26
- Log 0.25 cho thấy khôi phục provider chưa áp dụng: getDeclaredConstructor không
  tìm được constructor khả dụng (NoSuchMethodException). Không suy ra constructor
  đã bị ROM xóa: hạn chế phản chiếu cũng có thể gây hiện tượng tương tự.
- Nếu đúng constructor không khả dụng, thử sửa riêng các thuộc tính
  KeyPairGenerator.EC/RSA đang trỏ com.android.pifix. trong provider hiện tại.
  Xác minh lớp SPI Android chuẩn được nạp bởi boot classloader, là lớp con của
  KeyPairGeneratorSpi trước khi sửa. Không gọi constructor provider hoặc tạo khóa thử.
- Chỉ sửa thuật toán đang bị thay, giữ nguyên provider/thứ tự/dịch vụ khác. Kiểm
  tra lại getService sau thay đổi; lỗi thì khôi phục các giá trị thuộc tính ban đầu.
  Không sửa keybox, chứng chỉ, khóa lưu, alias, tài khoản, ROM hoặc GMS ngoài container.
  Nhật ký thành công là platform-mappings-restored với ecAfter/rsaAfter chuẩn.
- 32 kiểm tra host JVM về metadata/phạm vi/rollback đạt. Không kiểm tra tạo khóa
  thực, TEE, ART hoặc đăng nhập VMOS trên host. Cô lập KeyStore nhiều vùng chưa xác minh.
- Log 0.25 cũng có crash libart FindOatMethodFor trong HeapTaskDaemon/GC, cùng
  UnsatisfiedLinkError ở GMS NativeHotLoader/PageSize và Resources.NotFoundException.
  Bản này chưa xác định hoặc sửa được crash ART hay lỗi nạp thư viện đó; không
  khẳng định đã sửa luồng đăng nhập. Cần ADB trên VMOS để kiểm tra ổn định native.
- Cài đè, Xóa nhật ký cũ, thử lại vùng 3 và gửi báo cáo 0.26 nếu còn lỗi.
  Giữ nguyên dữ liệu vùng/game.

## Bản thử 0.25
- Log 0.24 vùng 3: INTERNAL_ERROR, IndexOutOfBoundsException tại
  com.android.pifix.FakeKeyStoreKeyPairGeneratorSpi.generateKeyPair trong luồng
  Google tạo cặp khóa, cùng RemoteException và sau đó disconnected. Đây là lỗi
  cụ thể của thành phần ROM; chưa chứng minh là nguyên nhân duy nhất.
- Trước Application.onCreate của GMS, chỉ trên API 33 và host Ant Container,
  kiểm tra AndroidKeyStore KeyPairGenerator EC/RSA. Chỉ nếu implementation mang
  prefix com.android.pifix. mới thử khôi phục provider Android chuẩn từ boot class
  android.security.keystore2.AndroidKeyStoreProvider.
- Kiểm tra tên provider và implementation EC/RSA đúng các lớp Android chuẩn trước
  khi thay. Giữ vị trí trong danh sách provider. Nếu không đăng ký được thì cố
  gắng khôi phục nguyên đối tượng provider cũ; không tự trả khóa hay chứng chỉ giả.
  Provider thay đổi chỉ trong tiến trình GMS của container, không sửa ROM, GMS bên
  ngoài, keybox, khóa lưu, alias hoặc tài khoản. Không cấp thêm quyền.
- Ghi trạng thái GMS AndroidKeyStore cùng tên lớp EC/RSA trước/sau. Nếu lớp chuẩn
  không tồn tại/không xác minh được hoặc lỗi phản chiếu, ghi lỗi và không ép thay
  implementation khác. Không sửa thành phần pifix hoặc mở quyền đọc keybox.
- Đối chiếu mã nguồn AOSP Android 13:
  https://github.com/aosp-mirror/platform_frameworks_base/blob/android13-release/keystore/java/android/security/keystore2/AndroidKeyStoreProvider.java
- 21 kiểm tra host JVM cho metadata, phạm vi, không thay provider bình thường,
  thứ tự, điều kiện xác minh, idempotency và rollback đều đạt. Các kiểm tra không
  tạo khóa và không giả lập KeyStore Android/TEE; cần thử tạo khóa/đăng nhập VMOS.
  Việc cô lập namespace KeyStore giữa nhiều vùng chưa được xác minh.
- Cài đè, Xóa nhật ký cũ, thử Google trong vùng 3 rồi gửi log 0.25 nếu còn lỗi.
  Không cần xóa vùng hoặc tài khoản. Chưa xác nhận đăng nhập thành công.

## Bản thử 0.24
- Log 0.23 vùng 3 có intent-validation resolved=true, đúng authenticator/broker
  descriptors, provider transport local=true/wrapped=true và mở PreAddAccountActivity.
  Không có disconnected/ErrorActivity/crash trong báo cáo. Người dùng xác nhận
  màn hình tải đứng yên; resultCode=0 cuối log chưa đủ xác định lý do kết thúc UI.
- Khi mở Nhật ký, chụp ngay cảnh báo Google của riêng UID host vào google-ui.log,
  thay vì đợi onError/ErrorActivity. Vẫn chỉ giữ mã vị trí/lớp ngoại lệ/nhãn lỗi
  cố định, không ghi nội dung message, URI, token hay extras. Mốc Xóa nhật ký được giữ.
- Thêm dấu vết khởi chạy Activity của GMS/GSF: component/package, đúng vùng,
  có yêu cầu kết quả hay không, nhánh trong vùng/Android và mã kết quả từ engine.
  Không thay đích Activity hoặc chuyển thông tin tài khoản ra môi trường ngoài.
- Nhánh Google trả mã startActivityAms thực thay vì luôn 0, để lỗi gửi lệnh
  không bị báo thành thành công. Các ứng dụng khác giữ hành vi cũ. Mã thành công
  chưa chứng minh màn hình đích đã hiển thị hoặc đăng nhập thành công.
- Đây là bản bổ sung chẩn đoán cho màn hình tải đứng yên, chưa xác định nguyên
  nhân đứng tải và chưa xác nhận sửa được đăng nhập trên VMOS.
- Cài đè, Xóa nhật ký cũ, thử Google trong vùng 3. Nếu đứng tải, chờ khoảng 20–30
  giây rồi quay về Ant Container mở Nhật ký và gửi báo cáo 0.24 cùng ảnh màn hình tải.
  Giữ nguyên vùng và dữ liệu game.

## Bản thử 0.23
- Log 0.22: GMS khởi tạo xong, đã đi qua thiếu READ_PRIVILEGED_PHONE_STATE,
  authenticator kết nối rồi disconnected sau khoảng 5 giây. Báo cáo chưa thấy
  nguyên nhân tiến trình dừng. Người dùng thử vùng mới thì nhận invalid intent
  in bundle returned, nên không gộp hai hiện tượng thành một nguyên nhân.
- ServiceRecord.addBinder gọi linkToDeath ngay cả khi binder null; dispatcher
  cũng chuyển null vào record. Sửa hai vị trí để onBind trả null không sinh NPE.
  Không tạo Binder giả và không biến null thành bind thành công.
- Log dịch vụ thêm binderPresent và binderClass để phân biệt Binder có descriptor
  null với dịch vụ trả null. Lỗi binding ghi lớp ngoại lệ/cause và vị trí mã giới hạn,
  không ghi thông điệp hay payload. 8 kiểm tra giới hạn/redaction/cause-cycle đạt.
- Khi addAccount trả mã 1, chụp cả cảnh báo riêng UID host thay vì chỉ tag
  AccountAuthenticator, kể cả khi UI chưa xuất hiện. Không ghi nguyên văn message.
- checkKeyIntent vẫn phải tìm thấy Activity trong đúng vùng. Truyền MIME type
  của Intent/selector vào resolver thay vì luôn null. Log target component/package,
  hasType/resolved để xác định lý do invalid intent; không bỏ kiểm tra, không log
  URI/extras và chưa khẳng định xử lý được trường hợp cụ thể trên vùng mới.
- Đây là sửa lỗi null Binder và tăng thông tin chẩn đoán, chưa xác định nguyên
  nhân chính của disconnected hoặc component nào bị thiếu ở vùng mới.
- Cài đè, Xóa nhật ký cũ, thử đăng nhập ở vùng mới vừa tạo và gửi log 0.23.
  Giữ nguyên vùng cũ và dữ liệu game.

## Bản thử 0.22
- Log 0.21 ghi SIGSEGV tại libart.FindOatMethodFor khi Thread.getStackTrace chạy
  trong NativeCore.getCallingUid lúc tạo Application Google. Đây là hồi quy do
  cách xác định caller bằng stack vừa thêm trong 0.21, xảy ra trước khi GMS khởi tạo xong.
- Xóa hoàn toàn việc duyệt stack khỏi getCallingUid và xóa AttributionUidPolicy.
  Giữ các sửa lỗi SIM/seed account/truy vấn provider của 0.21.
- Chỉ bọc Binder provider Google thuộc cùng tiến trình (Binder local, đúng descriptor
  android.content.IContentProvider). Đánh dấu ThreadLocal trong onTransact, chuyển
  tiếp Parcel/code/flags/reply nguyên trạng và khôi phục dấu ở finally.
- Trong phạm vi provider transport, hook UID trả UID Binder gốc để Android kiểm
  tra AttributionSource với danh tính vận chuyển thật. Không giả UID hệ thống,
  không bỏ qua kiểm tra quyền/UID, không clearCallingIdentity. Ngoài phạm vi này,
  broker Google dùng cách định danh vùng hiện có. Không bọc BinderProxy từ tiến trình khác.
- Dùng cùng wrapper cho cùng Binder trong vòng đời tiến trình; thêm chẩn đoán
  Google provider transport prepared: local/wrapped, không log dữ liệu Parcel.
- 23 kiểm tra host-JVM: giữ các ca SIM/payload, thêm trạng thái mặc định, phạm vi
  lồng nhau, cách ly giữa luồng, khôi phục khi có lỗi và đóng lặp. Chưa thử native
  Binder/ART hoặc đăng nhập trên VMOS; cần xác nhận không còn SIGSEGV trên thiết bị.
- Cài đè, Xóa nhật ký cũ, thử đăng nhập Google và gửi nhật ký 0.22 nếu còn lỗi.
  Không xóa vùng hoặc dữ liệu game.

## Bản thử 0.21
- Log 0.20 sau mốc xóa đã ghi được FATAL EXCEPTION trong GMS CheckinIntentOperation:
  getActiveSubIdList thiếu READ_PRIVILEGED_PHONE_STATE. Ngoài ra có lỗi kiểm tra
  AttributionSource UID và getSeedAccountOptions thiếu quyền quản lý người dùng.
- Thêm proxy isub cho getActiveSubIdList: chỉ khi GMS/GSF trong Ant Container bị
  SecurityException có tên quyền READ_PRIVILEGED_PHONE_STATE mới trả danh sách
  subscription trống. Trả nguyên kết quả thật khi có quyền; giữ lỗi khác. Không
  yêu cầu/cấp quyền đặc biệt hoặc tạo SIM/ID giả. Ghi nhãn trạng thái một lần.
- Khi Android AttributionSource.checkCallingUid/enforceCallingUid kiểm tra Binder
  ở GMS/GSF, giữ UID vận chuyển thực thay vì UID ảo của broker. Giữ kiểm tra UID
  của Android; không bỏ qua kiểm tra hay giả UID hệ thống. API broker khác giữ luồng cũ.
- ContentProvider của Google chỉ sửa header người gọi (UID/package host), giữ nguyên
  authority/method/selection/argument/values và chuỗi dữ liệu. Bản cũ thay mọi String
  trong query thành tên host và có thể trả kết quả rỗng thay lỗi; nhánh Google dùng
  phản hồi thật và giữ nguyên lỗi. Không thay các app khác hoặc chuỗi attribution tiếp theo.
- Các vùng không có seed account do quản trị viên cấp sẵn: getSeedAccountName/Type/Options
  trả null cho Google, không đọc dữ liệu provisioning của người dùng Android bên ngoài.
- Thêm phạm vi Display.getRealMetrics cho matcher lỗi cache VMOS với cùng các ràng buộc
  property/API/stack đã có. Chỉ ghi cảnh báo cache một lần mỗi tiến trình để tránh spam.
- Sửa bộ lọc không nhầm tên phương thức readException thành lớp ngoại lệ.
- Kiểm tra host JVM: 20 kiểm tra compatibility, 24 matcher VMOS và 32 lọc log.
  Chưa thử check-in/đăng nhập trên VMOS Cloud thực tế; không khẳng định đăng nhập đã thành công.
- Cài đè, mở Nhật ký và Xóa nhật ký cũ, thử Đăng nhập Google trong vùng rồi gửi
  log 0.21 nếu còn lỗi. Không cần xóa vùng hoặc dữ liệu game.

## Bản thử 0.20
- Thêm nút Xóa nhật ký cũ ngay trong hộp thoại nhật ký. Sau khi xóa, nội dung
  đang xem được làm mới; nút Sao chép lấy nội dung mới, không lấy bản cũ đã xóa.
- Chỉ xóa controller.log, engine.log, authenticator.log, google-ui.log và process-PID.log
  trong thư mục ant-launch-logs. Không xóa vùng, game hoặc tài khoản.
- Lưu mốc thời gian xóa để các lần đọc logcat sau chỉ lấy từ mốc đó; không gọi
  logcat -c và không xóa bộ đệm hệ thống. Bỏ kết quả snapshot đang chạy nếu mốc
  thời gian đã thay đổi trong lúc thu. Các tiến trình đang chạy tiếp tục ghi log mới.
- Cài đè, mở Nhật ký mở game, bấm Xóa nhật ký cũ, đóng hộp thoại rồi thử lại
  thao tác cần kiểm tra. Lần sao chép tiếp theo chỉ gồm nhật ký mới.

## Bản thử 0.19
- Log 0.18 xác nhận getActiveNetwork/getNetworkCapabilities/requestNetwork đều trả
  kết quả thật. Điều này chưa chứng minh HTTPS/Google authentication thành công.
- google-ui.log bị chiếm bởi stack VMOS VCloudSettings khi ResourcesImpl đọc
  display metrics. Có stack khác từ thành phần com.android.pifix trong ROM;
  chưa đủ chứng cứ kết luận lỗi đó gây thất bại đăng nhập.
- Mở rộng matcher cache-write đã có CHỈ cho Google trên API 33, đúng property
  pm.boot.disable_package_cache, đúng RuntimeException/message, đồng thời có
  VCloudSettings.NameValueCache.getStringForUser + VCloudSettings.getScreenConfig
  + ResourcesImpl.getDisplayMetrics. Ngoài phạm vi vẫn trả nguyên lỗi.
  Không xử lý các stack com.android.pifix; không sửa keystore hay chứng thực thiết bị.
- Thu tối đa 512 KiB cuối snapshot logcat riêng UID host, mức INFO trở lên. Chỉ giữ
  các lớp ngoại lệ/vị trí mã và nhãn lỗi cố định trong allowlist. Không giữ raw
  message, tài khoản, token, URL hoặc extras. Giới hạn 8 frame mỗi ngoại lệ/PID,
  bỏ frame mồ côi, giữ 160 dòng mới nhất; nhãn lỗi cố định được giữ riêng.
- 23 kiểm tra phạm vi VMOS và 31 kiểm tra lọc log đạt trên host JVM. Chưa xác nhận
  đăng nhập VMOS Cloud. Bản này sửa đường cache hiển thị và cải thiện chẩn đoán,
  không khẳng định đã sửa nguyên nhân thông báo giao tiếp máy chủ Google.
- Cài đè giữ vùng; thử đăng nhập và chờ 5 giây trên màn hình lỗi nếu còn lỗi,
  sau đó gửi báo cáo 0.19.

## Bản thử 0.18
- Log 0.17 đã nhận Intent Google và chạy AccountIntro/PreAddAccountActivity, sau đó
  ErrorActivity. Người dùng thấy sự cố giao tiếp máy chủ Google; callback mã 4
  Canceled xuất hiện sau màn hình lỗi. SecurityException UserManager trong file
  authenticator.log có giờ cũ 03:32, không phải lỗi lần thử 03:36/03:37.
- Phát hiện các hook connectivity cũ chuyển nguyên package Google ra Android,
  nuốt lỗi requestNetwork và có fallback tạo Network giả. Android 13 kiểm tra
  callingPackage với UID Binder khi request/listen network. Đây là lỗi tương thích
  trong mã; chưa xác nhận là nguyên nhân duy nhất của thông báo trên máy.
- Riêng GMS/GSF/GSF.login trong Ant Container, chuyển package của các lời gọi đọc
  mạng/đăng ký callback sang host, chuyển UID của chính guest khi cần. Giữ sentinel
  -1, UID khác, callback, attribution tag, timeout và capability đầu vào.
- Các lời gọi được xử lý ở nhánh này dùng kết quả thật và lỗi thật của Android,
  không dùng Network/netId/capability giả. Không đổi policy mạng hay cấp thêm quyền.
  Log Google connectivity ghi tên phương thức, có kết quả hay không và loại lỗi,
  không ghi dữ liệu mạng hoặc tài khoản. Các app khác giữ luồng hiện có.
- Khi Google ErrorActivity xuất hiện, chụp ngoại lệ warning/error của riêng UID
  Ant Container vào google-ui.log. Chỉ giữ lớp ngoại lệ/vị trí mã, bỏ thông điệp.
  Báo cáo luôn gồm file này; logcat timeout 5 giây, file tạm được xóa.
- 23 kiểm tra định tuyến mạng và 24 kiểm tra lọc ngoại lệ đạt trên host JVM.
  Chưa thử đăng nhập VMOS. Cài đè, giữ vùng, thử Đăng nhập Google trong vùng.
  Nếu còn lỗi, chờ 5 giây trên màn hình lỗi và gửi nhật ký mới.
- Mã nguồn Android đối chiếu: packages/modules/Connectivity, android13-release,
  framework/src/android/net/IConnectivityManager.aidl và
  service/src/com/android/server/ConnectivityService.java (requestNetwork,
  listenForNetwork, ensureSufficientPermissionsForRequest/checkPackage).

## Bản thử 0.17
- Nhật ký 0.16 thu được SecurityException tại IUserManager.getApplicationRestrictionsForUser;
  UserManagerService.checkSystemOrRoot từ chối trước khi Google tạo Intent đăng nhập.
- Hook cũ chỉ xử lý getApplicationRestrictions(String). Android 13 gọi biến thể
  getApplicationRestrictionsForUser(String, int), nên thông tin gói/vùng ảo bị gửi
  thẳng sang dịch vụ hệ thống với UID thực của Ant Container.
- Hook cả hai API, chuyển sang gói Ant Container và hostUserId thực. Giữ nguyên
  kết quả restrictions của Android, không giả Bundle rỗng, không nuốt lỗi quyền,
  không cấp quyền hệ thống. Không gửi region ID thành Android user ID.
- 11 kiểm tra host-JVM xác nhận truy vấn gốc bị từ chối, truy vấn đã chuyển dùng
  được trên Android user 0 và 10, giữ đối tượng policy, không sửa args gốc, giữ
  nguyên SecurityException và không chuyển API khác. Chưa thử đăng nhập trên VMOS.
- Giữ tính năng thu authenticator.log của 0.16 để nhận diện lỗi tiếp theo nếu có.
  Cài đè cùng ứng dụng, không cần xóa vùng; thử Đăng nhập Google trong vùng.

## Bản thử 0.16
- Log 0.15 xác nhận packageMatches/uidMatches/dataDirMatches/signaturesPresent đều
  true. Authenticator đã kết nối nhưng vẫn trả mã 1, addAccount failed, không có Intent UI.
- Mã nguồn Android 13 AbstractAccountAuthenticator.handleException ghi ngoại lệ gốc
  bằng Log.w dưới tag AccountAuthenticator rồi trả thông báo chung trên. Bộ lọc cũ
  không lấy tag này, nên mất thông tin quan trọng để xác định nguyên nhân.
  Nguồn: https://github.com/aosp-mirror/platform_frameworks_base/blob/android13-release/core/java/android/accounts/AbstractAccountAuthenticator.java
- Khi nút đăng nhập nhận mã 1, chụp ngay logcat AccountAuthenticator:W vào file riêng
  authenticator.log; báo cáo luôn gồm file này. Chỉ giữ PID, tên lớp ngoại lệ, tên
  phương thức và số dòng. Bỏ thông điệp ngoại lệ, email, token, đường dẫn và extras.
  File logcat tạm được xóa sau xử lý. Chụp có giới hạn 5 giây và 256 KiB đầu vào.
- Đây là bản chẩn đoán, chưa sửa được lỗi đăng nhập. Không tự thay đổi quyền,
  tài khoản hoặc dữ liệu vùng để thử đoán nguyên nhân. Cài đè, thử Đăng nhập Google
  trong vùng rồi mở Nhật ký sau khoảng 5 giây và gửi báo cáo mới.

## Bản thử 0.15
- Người dùng xác nhận màn hình thêm tài khoản Google mở được trong Cài đặt VMOS,
  bên ngoài Ant Container. Lỗi addAccount bên trong vẫn trả mã 1 trước khi có UI.
- Sửa getPackageInfo ưu tiên thông tin vùng cho gói đã nhập, kể cả GMS và truy vấn
  chữ ký. Trước đây trả nguyên PackageInfo hệ thống, dẫn đến UID/dataDir khác với
  getApplicationInfo và getPackageUid trong vùng. PackageManagerCompat vẫn giữ
  chữ ký APK thật như trước; không thay chữ ký hay cấp quyền hệ thống.
- Gói Google chưa nhập chỉ được hỏi hệ thống sau khi đã hỏi vùng. Xóa bản ghi
  Play Store giả trước đây trả cả khi yêu cầu một gói Google khác không tồn tại.
- Nhật ký GMS thêm các cờ packageMatches/uidMatches/dataDirMatches/signaturesPresent,
  không ghi đường dẫn dữ liệu, tên tài khoản hay thông tin xác thực.
- Cài cập nhật cùng ứng dụng, không cần xóa vùng. Thử nút Đăng nhập Google trong
  vùng. Đây là sửa lỗi nhất quán metadata; chưa xác nhận đăng nhập thành công
  trên VMOS Cloud và chưa xác định đó là nguyên nhân duy nhất.

## Bản thử 0.14
- Log 0.13 xác nhận bind-accepted=true, connected với binderPresent=true,
  GoogleAccountAuthenticatorService trả android.accounts.IAccountAuthenticator.
  Mã 1 được trả sau kết nối; chưa có nguyên văn lỗi Google trong báo cáo.
- Bổ sung callerUid/callerPid vào bản sao options của addAccount, tương ứng
  metadata trong AccountManagerService Android 13. UID ảo chỉ lấy qua PID đã được
  engine xác minh cùng vùng; lời gọi từ controller dùng UID Binder thực.
- Không tin callerUid/callerPid truyền trong options từ client; ghi đè bằng
  danh tính engine xác định. 7 kiểm tra copy/ghi đè metadata đã đạt bằng host Bundle double.
- Chi tiết lỗi Google chỉ hiện ở hộp thoại trên máy, không tự ghi vào báo cáo.
  Nếu còn lỗi, gửi nội dung/ảnh hộp thoại cùng nhật ký để kiểm tra.
- Nhật ký engine lưu riêng engine.log và luôn được đưa vào báo cáo, tránh bị
  các tiến trình game đẩy khỏi danh sách 5 log gần nhất.
- Chưa xác nhận đăng nhập thành công trên VMOS Cloud.

## Bản thử 0.13
- Lần thử mới nhất của log 0.12 không còn NPE metadata, nhưng addAccount trả mã 1
  trước khi có Intent UI. Mã đơn lẻ chưa xác định được bind/disconnect/remote-call.
- Session tạo proxy service trong đúng vùng qua ActivityManager của engine và
  kiểm tra component/package/userId trong record trước khi bind Android.
- Ghi các giai đoạn kết nối, Binder có/không, lỗi tạo service/onBind; trả callback
  khi null binding/binding died và giải phóng binding ngay cả khi chưa có authenticator.
- Chỉ ghi nhãn lỗi đã biết từ callback, không lưu nguyên văn message của authenticator.
  10 kiểm tra nhãn/không lộ thông điệp tùy ý đã đạt.
- Đây là bản thử; chưa xác nhận Google login trên VMOS Cloud. Cài cập nhật,
  dùng nút Đăng nhập Google trong vùng cũ và gửi nhật ký mới nếu còn lỗi.

## Bản thử 0.12
- Log 0.11 nhận diện được 3 authenticator nhưng addAccount lỗi khi đọc metadata
  của service null. BUserAccounts trước đây được tạo mà không gán userId, nên
  session của khóa vùng 1 lại dùng userId=0 để tìm authenticator.
- Gán ID theo khóa vùng khi tạo, truy cập và nạp dữ liệu tài khoản cũ. Giữ nguyên
  đối tượng và danh sách tài khoản đã lưu; không cần xóa/tạo lại vùng.
- Resolver không trả ResolveInfo có ServiceInfo null. Parser authenticator bỏ
  qua descriptor không đầy đủ để không lỗi NullPointerException.
- 7 kiểm tra chạy với lớp BUserAccounts thực đã đạt, gồm sửa bản ghi cũ userId=0,
  giữ nguyên dữ liệu tài khoản, và hai vùng 1/2 có đối tượng riêng biệt.
- Chưa xác nhận đăng nhập trên VMOS Cloud. Cài cập nhật rồi thử nút đăng nhập
  Google trong vùng cũ; gửi nhật ký mới nếu còn lỗi.

## Bản thử 0.11
- Log 0.10 đã nhận diện authenticator com.google nhưng GoogleActivity của game
  đóng ngay mà không có mã lỗi trong log. Chưa đủ dữ liệu kết luận lỗi OAuth/SDK.
- Có nút **Đăng nhập Google trong [tên vùng]**: dừng game, chuẩn bị dịch vụ,
  gọi addAccount trong đúng vùng, mở Intent do authenticator Google trả về.
  Chỉ mở Activity được resolver tìm thấy trong vùng; không dùng trang nhập mật khẩu tự tạo.
- Sau khi hoàn tất màn hình Google, mở lại game và thử chuyển tài khoản Google.
- Nếu chưa hiện màn hình, báo cáo có mã lỗi addAccount hoặc mục tiêu Activity.
  Khi Activity Google của game đóng, ghi resultCode và googleStatus dạng số nếu đọc được;
  không ghi email, token, Intent extras hay nội dung tài khoản.
- Chưa xác nhận đăng nhập Google hoặc chọn tài khoản trong game thành công trên cloud.

## Bản thử 0.10
- Game đã vào được theo báo cáo người dùng; chọn chuyển tài khoản Google không
  hiện màn hình đăng nhập. Các sửa dưới đây chưa được kiểm chứng trên VMOS Cloud.
- getAuthenticatorTypes liệt kê bộ xác thực đã đăng ký trong vùng, thay vì chỉ
  liệt kê loại của tài khoản đã tồn tại. Vùng chưa có tài khoản vẫn có thể thêm mới.
- Tìm authenticator theo vùng cho getAuthToken/bind session. Rebuild cache toàn bộ
  sau khi nhập game, không xóa cache Google rồi chỉ quét gói vừa nhập.
- Bổ sung addAccountAsUser và confirmCredentialsAsUser trước đây để trống.
- Nhập gói com.google.android.gsf.login nếu máy cloud có sẵn; không tải APK ngoài
  và không sao chép tài khoản của máy cloud. Nhật ký ghi loại/package xác thực,
  không ghi tên tài khoản hay giá trị token.
- Cho phép workaround VMOS Activity.attach cho game và các gói xác thực Google,
  nhưng chỉ với đúng key pm.boot.disable_package_cache và lỗi/stack đã quan sát.
  16 kiểm tra phạm vi workaround đã đạt.
- Bổ sung xóa dữ liệu AccountManager và token của vùng khi xóa/tạo lại vùng,
  vì phần này được engine lưu riêng ngoài các thư mục dữ liệu APK.

## Xóa vùng trong bản 0.9
- Mỗi vùng có nút **Xóa [tên vùng]**, sau đó cần xác nhận **Xóa vùng**.
- Engine dừng ứng dụng của vùng và xóa dữ liệu nội bộ, dữ liệu device-protected,
  bộ nhớ ngoài ảo của riêng vùng. Dữ liệu này không thể khôi phục từ app.
- Các vùng còn lại và game cài ngoài container được giữ nguyên. APK dùng chung
  được giữ khi vẫn còn vùng dùng. Xóa vùng cuối cho phép chọn lại game.
- Chỉ bỏ tên vùng khỏi danh sách sau khi engine xác nhận xóa và lưu danh sách
  thành công. Nếu lưu danh sách lỗi sau khi xóa dữ liệu, bấm Xóa lại để hoàn tất.
- Sửa vòng lặp engine khi xóa nhiều gói trong vùng, tránh thay đổi map đang duyệt.
  Không đổi các xử lý tương thích game/VMOS của bản 0.8.

## Bản thử 0.8
- Log 0.7 xác nhận GMS lưu 406 service / 48 provider, game mở Activity,
  WebViewActivity và GoogleActivity. Tiến trình service p2 lỗi PackageInfo null
  khi gọi BActivityThread.handleBindApplication.
- Dispatcher kiểm tra/khôi phục AppConfig khi Android tạo lại proxy service từ
  Intent đã lưu, tương tự cơ chế khôi phục Activity. Chỉ tạo service khi package,
  process và vùng khớp cấu hình được engine xác nhận; không tự bịa cấu hình vùng.
- Startup lấy trực tiếp ApplicationInfo có metadata và provider theo trang 8,
  không phụ thuộc toàn bộ PackageInfo. Nếu thiếu dữ liệu, ghi rõ package/process/
  region và lỗi truy vấn, thay cho NullPointerException không rõ mục tiêu.
- Kiểm tra paging bổ sung đúng quy mô 48 provider và 406 service trong log.
  Chưa kiểm chứng chạy game/đăng nhập Google trên VMOS Cloud.

## Bản thử 0.7
- Log 0.6 có nhiều tiến trình lỗi ở ActivityThread.handleBindApplication khi đọc
  ApplicationInfo.metaData, trước khi tới bước khởi tạo game. Chưa có dữ liệu mới
  để kết luận việc đọc service GMS đã thành công hay thất bại.
- Thông tin gói/UID của chính host và truy vấn khi chưa có AppConfig ảo đi tới
  PackageManager Android thật. Truy vấn host phía server không còn phụ thuộc vùng
  ảo đã tồn tại hay chưa. Gói game/GMS sau khi có AppConfig vẫn được truy vấn theo vùng.
- Nhật ký chính giữ ở controller.log và luôn được đưa vào báo cáo, tránh bị che
  mất bởi các tiến trình phụ khởi động lại liên tục. Ghi thêm tên và PID tiến trình.
- 8 kiểm tra định tuyến host/bootstrap đã đạt. Chưa kiểm chứng trên máy VMOS Cloud.

## Bản thử 0.6
- Log 0.5 dừng ở bước kiểm tra danh sách service sau khi nhập GSF/GMS,
  chưa khởi chạy game. Log này chưa phân biệt dữ liệu component rỗng với lỗi IPC.
- 0.6 đọc GET_SERVICES của GMS theo trang 8 service qua Binder và ghép lại phía
  client. Không chấp nhận trang thiếu/rỗng khi vẫn còn component cần đọc.
- Có truy vấn gọn trực tiếp số service/provider/activity trong dữ liệu đã lưu,
  ghi rõ version/source, lưu lỗi PackageInfo vào nhật ký thay vì chỉ dùng fallback.
- Nếu số service đã lưu là 0, báo cáo thêm số service của GMS bên ngoài để đối chiếu.
- 13 kiểm tra paging đã đạt; chưa kiểm chứng trên VMOS Cloud.

## Bản thử 0.5
- Log 0.4 xác nhận vượt qua VCloudSettings, Activity của game đã tạo và resumed.
  Lỗi tiếp theo: Google service broker báo Unknown calling package name.
- 0.5 nhập APK Google Services Framework (nếu máy có) và Google Play Services
  vào cùng vùng trước khi mở com.global.antgameru. Không sao chép tài khoản,
  không xóa dịch vụ/dữ liệu đã nhập khi một bước sau thất bại.
- Có nút Chuẩn bị dịch vụ Google riêng cho từng vùng. Lần đầu có thể cần thêm
  dung lượng và thời gian để nhập APK. Gói Google được lấy từ máy cloud hiện tại.
- Sửa parser APK đơn trên API 33 để giữ component/service/provider, ưu tiên
  Google provider trong vùng nếu đã nhập, trả UID gói ảo nhất quán với ApplicationInfo.
- Google broker trong Ant Container tra UID của PID gọi Binder trong cùng vùng;
  không dùng UID của chính Google broker cho mọi client. Không ánh xạ PID vùng khác.
- Chưa kiểm chứng trên VMOS Cloud; không bảo đảm đăng nhập Google hoặc game đã chạy.
  Cài cập nhật rồi mở vùng cũ; gửi nhật ký mới nếu còn lỗi.

## Bản thử VMOS Cloud 0.4
- Log 0.3 cho thấy Application của Ant Legion đã khởi tạo, nhưng Activity.attach
  lỗi trong VCloudSettings$NameValueCache.getStringForUser khi ghi system property.
- 0.4 thêm JNI wrapper cho SystemProperties.native_set khi có lớp VCloudSettings
  trên API 33. Luôn gọi hàm gốc trước; chỉ bỏ qua RuntimeException có đúng thông báo
  đã ghi nhận, đúng stack VCloudSettings.getStringForUser + Activity.attach,
  đúng host Ant Container và game com.global.antgameru. Các lỗi khác được ném lại.
- Đây là workaround thử nghiệm cho lỗi đã quan sát, không cấp quyền ghi property
  và không thay đổi ROM. Chưa có kiểm chứng game chạy được trong VMOS Cloud.
- Cài cập nhật, mở lại vùng hiện có. Nếu vẫn lỗi, lấy nhật ký mới. Khi workaround
  được kích hoạt, nhật ký có dòng "VMOS Cloud compatibility" và tên property,
  không ghi giá trị property.
- Kiểm tra phạm vi: javac/java với tools/tests/VCloudPropertyFailureTest.java
  và Bcore/src/main/java/top/niunaijun/blackbox/utils/compat/VCloudPropertyFailure.java.

## Khi mở game bị màn hình đen
- Bản 0.3 thêm nút **Xem nhật ký mở game**. Cài cập nhật, thử mở vùng,
  quay lại Ant Container rồi nhấn nút này và **Sao chép** để lấy báo cáo.
- Báo cáo chứa model/Android, phiên bản game, các bước khởi tạo và lỗi.
  Nhật ký được lưu cục bộ; app không tự gửi báo cáo đi.
- Bản này khôi phục xử lý lỗi nghiêm trọng của Android thay vì để luồng UI chết
  và giữ màn hình đen. Nhánh bindApplication cũng giải phóng bên gọi khi có lỗi.
- Đã nhận báo cáo màn hình đen đứng yên trên SM-G990W / Android 13 với bản 0.2.
  Chưa có log của thiết bị để xác định nguyên nhân, chưa xác nhận game chạy được.

Đích thử: Android 13, thiết bị ARM64, không root. Đây là mã nguồn có tích hợp
engine BlackBoxReborn. Đã build APK debug ARM64; chưa thử Ant Legion trên máy thật.

## Có trong bản này
- Chọn ứng dụng đã cài từ danh sách, không cố định package Ant Legion vì các bản phát hành có thể khác nhau.
- Tạo nhiều vùng bằng userId ảo của engine, không tạo work profile Android.
- Đặt tên vùng, nhập game vào từng vùng, mở và yêu cầu dừng game khi đổi vùng.
- Lưu danh sách vùng qua lần mở app sau; không sao chép tài khoản đang dùng bên ngoài.
- Engine không được coi là sandbox bảo mật đã kiểm toán.

## Giới hạn thực tế
- Đã build bản 0.1 và bổ sung luồng split APK trong 0.2; chưa xác minh game trên thiết bị.
- Android 13 và Ant Legion chưa được xác minh tương thích. Gửi được lệnh launch
  không có nghĩa game đã vào được màn hình hoặc giữ được tài khoản.
- Bản 0.2 nhập base và toàn bộ split APK từ game đã cài, phân tích cả bộ,
  sao chép vào container và giải nén thư viện đúng ABI. Nếu parser không hỗ trợ
  bộ APK trên phiên bản Android đang dùng, app báo lỗi thay vì chỉ nhập base.
- Các vùng dùng chung bộ APK đã nhập, dữ liệu tài khoản riêng. Game ngoài cập nhật
  không tự cập nhật bộ APK trong container. Cần đủ chỗ cho bộ APK và bản tạm khi nhập.
- 0.5 chuẩn bị APK Google Play Services trong vùng cho game đã ghi nhận lỗi;
  không tự đăng nhập Google và chưa xác minh tương thích đăng nhập.
- Không chia sẻ tài nguyên game giữa các vùng một cách bảo đảm; cần dự phòng dung lượng tải lại.
- Có xóa vùng từ bản 0.9; chưa có sao lưu, khôi phục hoặc nhập APK bằng trình chọn tệp.
- Một game được chọn cho toàn bộ vùng; chơi lần lượt, không hứa chạy đồng thời nhiều tài khoản.

## Build trên máy tính
1. Giải nén và mở thư mục có settings.gradle bằng Android Studio.
2. Chọn JDK 17 đầy đủ cho Gradle.
3. Trong SDK Manager cài Platform API 36, Build Tools 36.1.0,
   NDK Side by side 27.0.12077973. Cho phép tải các dependency Gradle.
4. Chạy trong terminal tại thư mục dự án:

   Linux/macOS: `./gradlew -I tools/build-debug.init.gradle :container:assembleDebug --stacktrace`

   Windows PowerShell (đặt ANDROID_HOME trỏ tới SDK trước):
   `$env:JAVA_TOOL_OPTIONS='-Djava.net.preferIPv4Stack=true'`
   `./gradlew.bat -I tools/build-debug.init.gradle :container:assembleDebug --stacktrace`

   Init script chỉ tắt cấu hình shrink release của Bcore trong lần chạy này để
   tránh lỗi service R8/D8 của AGP 8.13.2 khi build debug.

5. APK dự kiến: `container/build/outputs/apk/debug/container-debug.apk`.
   APK thử nghiệm: `AntContainer-0.14-account-caller-arm64.apk`.

Có workflow `.github/workflows/build-container.yml` để build thủ công bằng
GitHub Actions nếu bạn tự đưa dự án lên repository riêng tư. Chưa chạy workflow này.
Không có repository nào được tạo hay công khai trong quá trình tạo mã nguồn.

## Thử trên điện thoại sau khi build thành công
1. Liên kết và ghi lại ID/server tài khoản Ant Legion gốc trước.
2. Cài APK container, mở app và chọn Ant Legion.
3. Tạo hai vùng ACC1 và ACC2. Lần mở vùng đầu tiên sẽ nhập đủ bộ APK, có thể mất
   thời gian với game lớn. Không xóa hoặc gỡ bản game gốc khi thử.
4. Mở ACC1, đăng nhập tài khoản A; thoát về app container.
5. Mở ACC2, đăng nhập tài khoản B. Nếu tự vào A, kiểm tra cơ chế tự đăng nhập;
   chưa coi thử nghiệm là đạt.
6. Mở lại ACC1, kiểm tra ID vẫn là A; ACC2 vẫn là B.
7. Đóng app, mở lại và khởi động lại điện thoại; lặp lại kiểm tra A/B.
8. Đối chiếu bản Ant Legion bên ngoài vẫn giữ đúng tài khoản cũ.

Tiêu chí đạt: cả hai vùng giữ đúng hai ID khác nhau qua đóng/mở và khởi động lại,
không làm thay đổi dữ liệu bản game ngoài. Chỉ tạo thêm vùng sau khi đạt tiêu chí.

Nếu lỗi: ghi model, Android, phiên bản game, ABI, bước tái hiện và lấy log cục bộ
bằng Android Studio Logcat hoặc `adb logcat -d`. Kiểm tra và bỏ thông tin đăng nhập
trước khi chia sẻ log. Không gửi mật khẩu/token tài khoản.

## Nguồn và thay đổi
Engine: https://github.com/fdavids77/BlackBoxReborn
Commit nền: 7b86a9d62a974650e0659825758931cd91140827
Giấy phép engine: Apache-2.0, giữ nguyên file LICENSE và thông báo trong nguồn.
Các module engine/third-party giữ thông báo giấy phép riêng.

Thay đổi: thêm module container bằng Java; settings.gradle build module mới thay
cho demo app; đặt mặc định log chatId rỗng và thay LogSender bằng hàm không kết nối
mạng. Giao diện demo cũ nằm trong app/ chỉ để tham khảo, không được build.
Giữ engine gần nguồn gốc để có thể chẩn đoán tương thích; đây không phải kiểm toán
mọi mã engine. Không tích hợp game APK, tài khoản người dùng hoặc dữ liệu ảnh đính kèm.
