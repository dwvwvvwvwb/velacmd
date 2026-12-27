import device from "@system.device";

// 读取设备信息；失败时回退为空对象（按「不是手表」处理，宁可不显示标题）。
export function getDeviceInfo() {
  return new Promise((resolve) => {
    try {
      device.getInfo({
        success: (info) => resolve(info || {}),
        fail: () => resolve({}),
      });
    } catch (e) {
      resolve({});
    }
  });
}

// 顶部标题只在手表端显示：手表屏幕更宽（216–240dp），13–15px 设计字号实际约 17–19dp，看得清，
// 且 82px 可用宽度放得下完整 VelaCmd。手环（96–168dp，192 宽下 14px 仅约 7dp）一律不显示标题。
export function canShowTitle(info) {
  if (!info) return false;
  if (info.deviceType === "watch") return true;
  if (info.deviceType === "band") return false;
  // 旧平台没有 deviceType 时按屏幕物理宽度兜底（手表 432–480px 起，最大手环 336px）。
  return Number(info.screenWidth) >= 400;
}
