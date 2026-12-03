// Presentation only. API keys/permissions and policies remain server-owned.
export const batchPresentations={
 ACCOUNT:{title:'Nhập / Xuất tài khoản',description:'Nhập tài khoản từ CSV, xuất dữ liệu và theo dõi lịch sử xử lý.',
  fields:{username:'Tên đăng nhập',email:'Email',fullName:'Họ và tên',roles:'Vai trò',status:'Trạng thái'},
  filterLabels:{keyword:'Tìm kiếm',status:'Trạng thái',role:'Vai trò',sortBy:'Sắp xếp',direction:'Thứ tự'},
  filterValues:{status:{ACTIVE:'Đang hoạt động',INACTIVE:'Ngừng hoạt động',BANNED:'Bị khóa',SUSPENDED:'Tạm khóa',DELETED:'Đã xóa'},role:{USER:'Người dùng',ADMIN:'Quản trị viên',OWNER:'Chủ cơ sở',STAFF:'Nhân viên',ROLE_USER:'Người dùng',ROLE_ADMIN:'Quản trị viên',ROLE_OWNER:'Chủ cơ sở',ROLE_STAFF:'Nhân viên'}},
  policyTitles:['Chính sách nhập tài khoản','Tự động khởi tạo Rank','Bảo mật mật khẩu'],
  catchUp:{title:'Bổ sung Rank còn thiếu',targetLabel:'ID tài khoản',placeholder:'Nhập ID tài khoản USER',description:'Bổ sung Rank theo điều kiện môn thể thao và mùa giải. Elo hiện có không bị reset.'}},
};
const nonFilteringKeys=new Set(['sortBy','direction','sort','order','orderBy','ascending','page','size','pageSize']);
export function batchFilterChips(filters={},presentation={}){
 return Object.entries(filters).filter(([key,value])=>!nonFilteringKeys.has(key)&&value!==''&&value!=null).map(([key,value])=>{
  const raw=String(value),translated=presentation.filterValues?.[key]?.[raw];
  // Known identifier/sort codes must not leak as unexplained raw chips. Resource adapters can supply labels.
  const fallback=/^(?:id|asc|desc)$/i.test(raw)||/^\d+$/.test(raw)||/^[A-Z][A-Z_]+$/.test(raw)?'Đã chọn':raw;
  return {key,label:presentation.filterLabels?.[key]??presentation.fields?.[key]??'Điều kiện',value:translated??fallback};
 });
}
export const jobStatus={COMPLETED:'Hoàn tất',FAILED:'Thất bại',STARTING:'Đang chuẩn bị',STARTED:'Đang xử lý',STOPPING:'Đang dừng',STOPPED:'Đã dừng',ABANDONED:'Đã ngừng',UNKNOWN:'Chưa xác định'};
export const operationName=operation=>operation==='IMPORT'?'Nhập dữ liệu':operation==='EXPORT'?'Xuất dữ liệu':operation;
const codes={DUPLICATE_IN_FILE:'Trùng dữ liệu trong tệp',USERNAME_EXISTS:'Tên đăng nhập đã tồn tại',EMAIL_EXISTS:'Email đã tồn tại',INVALID_USERNAME:'Tên đăng nhập không hợp lệ',INVALID_EMAIL:'Email không hợp lệ',INVALID_FULLNAME:'Họ và tên không hợp lệ',INVALID_PASSWORD:'Mật khẩu không hợp lệ',COLUMN_COUNT:'Sai số cột',CREATED:'Đã tạo',ROW_COMMITTED:'Đã lưu',ROW_REJECTED:'Dòng bị từ chối',ROW_STOPPED_RECONCILE:'Cần đối chiếu dòng đã lưu',JOB_FAILED_REVIEW_COMMITTED_COUNTS_NO_AUTO_RETRY:'Tác vụ thất bại. Kiểm tra các dòng đã lưu; không tự gửi lại.',SUCCESS:'Thành công',REJECTED:'Bị từ chối',UNRESOLVED:'Cần đối chiếu'};
export function errorLabel(code){return codes[code]??`Mã kiểm tra: ${String(code)}`;}
export function rowErrorLabels(codes=[]){return [...new Set(codes.map(errorLabel))];}
export function jobTime(value){
 if(!value)return 'Chưa có thời gian';
 // Offset-less server LocalDateTime has no proven timezone; format its components without conversion.
 const plain=/^(\d{4})-(\d{2})-(\d{2})T(\d{2}):(\d{2})(?::(\d{2}))?(?:\.\d+)?$/.exec(value);
 if(plain)return `${plain[3]}/${plain[2]}/${plain[1]} ${plain[4]}:${plain[5]}:${plain[6]??'00'} (giờ máy chủ)`;
 if(/(?:Z|[+-]\d{2}:\d{2})$/i.test(value)){const d=new Date(value);if(!Number.isNaN(d.getTime()))return `${new Intl.DateTimeFormat('vi-VN',{dateStyle:'short',timeStyle:'medium',timeZone:'Asia/Ho_Chi_Minh'}).format(d)} (giờ Việt Nam)`;}
 return 'Thời gian chưa xác định';
}
