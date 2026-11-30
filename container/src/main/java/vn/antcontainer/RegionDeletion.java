package vn.antcontainer;

import java.util.Set;

/**
 * Quy trình xử lý xóa an toàn một vùng ảo (Region Deletion Flow).
 * 
 * <p>Nguyên tắc thiết kế:
 * <ul>
 *   <li>Kiểm tra tính hợp lệ và quyền sở hữu (owned check) trước khi xóa.</li>
 *   <li>Thực hiện xóa dữ liệu vật lý của vùng trong engine trước.</li>
 *   <li>Chỉ xóa vùng khỏi danh sách quản lý (forget) sau khi thao tác engine thành công.</li>
 *   <li>Nếu có lỗi xảy ra ở bất kỳ bước nào, vùng vẫn được giữ lại để người dùng có thể thử lại.</li>
 * </ul>
 */
final class RegionDeletion {
    interface DeleteData { void run(int id) throws Exception; }
    interface ForgetRegion { void run(int id) throws Exception; }
    static void run(int id, Set<Integer> owned, DeleteData deleteData, ForgetRegion forget) throws Exception {
        if (id <= 0 || !owned.contains(id)) throw new IllegalArgumentException("Vùng không hợp lệ.");
        deleteData.run(id);
        forget.run(id);
    }
}
