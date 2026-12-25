export interface TownshipNode {
  name: string;
  lat: number;
  lng: number;
}

export interface DistrictNode {
  code: string;
  name: string;
  lat: number;
  lng: number;
  towns: TownshipNode[];
}

export interface MatchedTownship {
  province: string;
  city: string;
  district: string;
  town: string;
  distanceKm: number;
}

/**
 * 清远市 8 个县市区及全部 85 个乡镇/街道纯离线行政区划与中心坐标字典
 * 严格遵循零第三方地图 SDK 红线，本地毫秒级 Haversine 定位匹配
 */
export const QINGYUAN_DISTRICTS: DistrictNode[] = [
  {
    code: '441802',
    name: '清城区',
    lat: 23.6978,
    lng: 113.0609,
    towns: [
      { name: '凤城街道', lat: 23.7024, lng: 113.0588 },
      { name: '东城街道', lat: 23.7195, lng: 113.0812 },
      { name: '洲心街道', lat: 23.6795, lng: 113.0631 },
      { name: '横荷街道', lat: 23.6585, lng: 113.0472 },
      { name: '源潭镇', lat: 23.6811, lng: 113.2185 },
      { name: '龙塘镇', lat: 23.5968, lng: 113.0814 },
      { name: '石角镇', lat: 23.5416, lng: 112.9712 },
      { name: '飞来峡镇', lat: 23.7986, lng: 113.2683 },
    ],
  },
  {
    code: '441803',
    name: '清新区',
    lat: 23.7482,
    lng: 112.9852,
    towns: [
      { name: '太和镇', lat: 23.7482, lng: 112.9852 },
      { name: '太平镇', lat: 23.6869, lng: 112.8384 },
      { name: '山塘镇', lat: 23.6224, lng: 112.9125 },
      { name: '三坑镇', lat: 23.7021, lng: 112.7623 },
      { name: '龙颈镇', lat: 23.8513, lng: 112.9481 },
      { name: '禾云镇', lat: 23.9542, lng: 112.9312 },
      { name: '浸潭镇', lat: 24.0638, lng: 112.8614 },
      { name: '石潭镇', lat: 24.1652, lng: 112.8129 },
    ],
  },
  {
    code: '441881',
    name: '英德市',
    lat: 24.1862,
    lng: 113.4148,
    towns: [
      { name: '英城街道', lat: 24.1862, lng: 113.4148 },
      { name: '沙口镇', lat: 24.3752, lng: 113.4381 },
      { name: '望埠镇', lat: 24.2519, lng: 113.4926 },
      { name: '横石水镇', lat: 24.2918, lng: 113.6624 },
      { name: '桥头镇', lat: 24.3651, lng: 113.6852 },
      { name: '青塘镇', lat: 24.3025, lng: 113.7981 },
      { name: '白沙镇', lat: 24.2284, lng: 113.7412 },
      { name: '大镇镇', lat: 24.1782, lng: 113.6124 },
      { name: '东华镇', lat: 24.1524, lng: 113.5518 },
      { name: '大站镇', lat: 24.1426, lng: 113.4285 },
      { name: '西牛镇', lat: 24.0351, lng: 113.1826 },
      { name: '九龙镇', lat: 24.1329, lng: 112.9854 },
      { name: '浛洸镇', lat: 24.2314, lng: 113.1928 },
      { name: '大湾镇', lat: 24.3682, lng: 113.1325 },
      { name: '石灰铺镇', lat: 24.2895, lng: 113.2712 },
      { name: '石牯塘镇', lat: 24.4215, lng: 113.2684 },
      { name: '下太镇', lat: 23.9524, lng: 113.4912 },
      { name: '波罗镇', lat: 24.4782, lng: 113.1024 },
      { name: '横石塘镇', lat: 24.3514, lng: 113.3412 },
      { name: '大洞镇', lat: 24.0412, lng: 113.3125 },
      { name: '连江口镇', lat: 23.9684, lng: 113.3412 },
      { name: '黎溪镇', lat: 23.8614, lng: 113.3218 },
      { name: '水边镇', lat: 24.0482, lng: 113.0912 },
      { name: '黄花镇', lat: 24.1852, lng: 112.9314 },
    ],
  },
  {
    code: '441882',
    name: '连州市',
    lat: 24.7801,
    lng: 112.3812,
    towns: [
      { name: '连州镇', lat: 24.7801, lng: 112.3812 },
      { name: '保安镇', lat: 24.8524, lng: 112.4821 },
      { name: '星子镇', lat: 24.9482, lng: 112.5684 },
      { name: '龙坪镇', lat: 24.8124, lng: 112.4612 },
      { name: '西岸镇', lat: 24.8612, lng: 112.3318 },
      { name: '东陂镇', lat: 24.9284, lng: 112.3125 },
      { name: '丰阳镇', lat: 24.9712, lng: 112.2684 },
      { name: '西江镇', lat: 24.6712, lng: 112.4512 },
      { name: '九陂镇', lat: 24.7024, lng: 112.3712 },
      { name: '大路边镇', lat: 25.0312, lng: 112.5784 },
      { name: '瑶安瑶族乡', lat: 24.9812, lng: 112.4412 },
      { name: '三水瑶族乡', lat: 25.0612, lng: 112.4012 },
    ],
  },
  {
    code: '441821',
    name: '佛冈县',
    lat: 23.8794,
    lng: 113.5326,
    towns: [
      { name: '石角镇', lat: 23.8794, lng: 113.5326 },
      { name: '水头镇', lat: 23.9082, lng: 113.6612 },
      { name: '汤塘镇', lat: 23.7612, lng: 113.5124 },
      { name: '龙山镇', lat: 23.6912, lng: 113.4512 },
      { name: '高岗镇', lat: 23.9812, lng: 113.6124 },
      { name: '迳头镇', lat: 23.8612, lng: 113.6012 },
    ],
  },
  {
    code: '441823',
    name: '阳山县',
    lat: 24.4658,
    lng: 112.6412,
    towns: [
      { name: '阳城镇', lat: 24.4658, lng: 112.6412 },
      { name: '岭背镇', lat: 24.5812, lng: 112.6912 },
      { name: '青莲镇', lat: 24.3812, lng: 112.7124 },
      { name: '七拱镇', lat: 24.3512, lng: 112.5612 },
      { name: '太平镇', lat: 24.3712, lng: 112.4712 },
      { name: '黎埠镇', lat: 24.5124, lng: 112.5012 },
      { name: '小江镇', lat: 24.4312, lng: 112.5512 },
      { name: '黄坌镇', lat: 24.6412, lng: 112.6612 },
      { name: '江英镇', lat: 24.3124, lng: 112.8124 },
      { name: '杜步镇', lat: 24.2912, lng: 112.6512 },
      { name: '杨梅镇', lat: 24.2512, lng: 112.5412 },
      { name: '大崀镇', lat: 24.4912, lng: 112.7412 },
      { name: '秤架瑶族乡', lat: 24.7212, lng: 112.8212 },
    ],
  },
  {
    code: '441826',
    name: '连南瑶族自治县',
    lat: 24.7261,
    lng: 112.2882,
    towns: [
      { name: '三江镇', lat: 24.7261, lng: 112.2882 },
      { name: '大麦山镇', lat: 24.5512, lng: 112.2712 },
      { name: '寨岗镇', lat: 24.4812, lng: 112.3712 },
      { name: '三排镇', lat: 24.6512, lng: 112.2512 },
      { name: '涡水镇', lat: 24.6612, lng: 112.1612 },
      { name: '大坪镇', lat: 24.5712, lng: 112.1812 },
      { name: '香坪镇', lat: 24.6312, lng: 112.3412 },
    ],
  },
  {
    code: '441825',
    name: '连山壮族瑶族自治县',
    lat: 24.5754,
    lng: 112.0962,
    towns: [
      { name: '吉田镇', lat: 24.5754, lng: 112.0962 },
      { name: '太保镇', lat: 24.6184, lng: 112.1312 },
      { name: '禾洞镇', lat: 24.6852, lng: 112.0412 },
      { name: '永和镇', lat: 24.5212, lng: 112.0112 },
      { name: '福堂镇', lat: 24.4312, lng: 112.0512 },
      { name: '小三江镇', lat: 24.3312, lng: 112.1112 },
      { name: '上帅镇', lat: 24.2712, lng: 112.0212 },
    ],
  },
];

function haversineKm(lat1: number, lng1: number, lat2: number, lng2: number): number {
  const toRad = (deg: number) => (deg * Math.PI) / 180;
  const R = 6371;
  const dLat = toRad(lat2 - lat1);
  const dLng = toRad(lng2 - lng1);
  const a =
    Math.sin(dLat / 2) ** 2 +
    Math.cos(toRad(lat1)) * Math.cos(toRad(lat2)) * Math.sin(dLng / 2) ** 2;
  return R * 2 * Math.atan2(Math.sqrt(a), Math.sqrt(1 - a));
}

/** 根据原生 GPS 经纬度离线匹配清远市最近区县与乡镇 */
export function matchNearestTownship(lat: number, lng: number): MatchedTownship {
  let best: MatchedTownship = {
    province: '广东省',
    city: '清远市',
    district: '清城区',
    town: '凤城街道',
    distanceKm: Number.POSITIVE_INFINITY,
  };

  for (const district of QINGYUAN_DISTRICTS) {
    for (const town of district.towns) {
      const dist = haversineKm(lat, lng, town.lat, town.lng);
      if (dist < best.distanceKm) {
        best = {
          province: '广东省',
          city: '清远市',
          district: district.name,
          town: town.name,
          distanceKm: Number(dist.toFixed(2)),
        };
      }
    }
  }
  return best;
}
