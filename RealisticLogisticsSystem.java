import java.util.*;
import java.util.stream.Collectors;

public class RealisticLogisticsSystem {

    // =============================================================
    // 1. VERİ YAPILARI
    // =============================================================

    static class TruckType {
        String id;
        double batteryCapacity;
        double consumption;
        int maxLoad;

        public TruckType(String id, double bat, double cons, int load) {
            this.id = id;
            this.batteryCapacity = bat;
            this.consumption = cons;
            this.maxLoad = load;
        }
    }

    static class TruckInstance {
        TruckType type;
        double currentBattery;
        double currentLoadWeight = 0;
        List<DeliveryOrder> assignedOrders = new ArrayList<>();

        public TruckInstance(TruckType type) {
            this.type = type;
            this.currentBattery = type.batteryCapacity;
        }

        public TruckInstance copy() {
            TruckInstance copy = new TruckInstance(this.type);
            copy.currentBattery = this.currentBattery;
            copy.currentLoadWeight = this.currentLoadWeight;
            copy.assignedOrders = new ArrayList<>(this.assignedOrders);
            return copy;
        }

        public boolean canLoad(int weight) {
            return (currentLoadWeight + weight) <= type.maxLoad;
        }

        public void loadOrder(DeliveryOrder order) {
            assignedOrders.add(order);
            currentLoadWeight += order.weight;
        }
    }

    static class DeliveryOrder {
        String name;
        int km;
        int weight;
        double trafficFactor; // Bu bölgeye giden yolun (segmentin) trafik yoğunluğu

        public DeliveryOrder(String name, int km, int weight, double traffic) {
            this.name = name;
            this.km = km;
            this.weight = weight;
            this.trafficFactor = traffic;
        }
    }

    static class LocationPoint {
        String name;
        int km;
        String type;
        int chargeSpeed;

        public LocationPoint(String name, int km, String type, int speed) {
            this.name = name;
            this.km = km;
            this.type = type;
            this.chargeSpeed = speed;
        }
    }

    // =============================================================
    // YENİ: DETAYLI ROTA SONUCU
    // =============================================================

    static class RouteResult {
        boolean success = true;
        double outboundEnergy = 0;
        double returnEnergy = 0;
        double totalEnergy = 0;
        
        // DETAYLI SÜRE BİLGİLERİ
        double outboundDriveTime = 0;    // Gidiş sürüş süresi (şarj hariç)
        double outboundChargeTime = 0;   // Gidiş şarj süreleri
        double outboundTotalTime = 0;    // Gidiş toplam
        
        double returnDriveTime = 0;      // Dönüş sürüş süresi (şarj hariç)
        double returnChargeTime = 0;     // Dönüş şarj süreleri
        double returnTotalTime = 0;      // Dönüş toplam
        
        double totalTime = 0;            // Genel toplam
        
        String failPoint = "";
        List<String> chargeLog = new ArrayList<>();
        List<String> segmentLog = new ArrayList<>();
    }

    // =============================================================
    // YENİ: KARŞILAŞTIRMA SONUCU
    // =============================================================

    static class ComparisonResult {
        String method;
        double energy;
        double time;
        double carbon;
        double kveSimple;
        double kveLogistics;

        public ComparisonResult(String method) {
            this.method = method;
        }

        @Override
        public String toString() {
            return String.format("%-25s | ⚡%.0f kWh | ⏱️%.2fh | 🌍%.0f kg | KVE:%.3f | KVE-L:%.2f",
                    method, energy, time, carbon, kveSimple, kveLogistics);
        }
    }

    // =============================================================
    // YENİ: ATAMA ÇÖZÜMÜ (Geliştirilmiş)
    // =============================================================

    static class AssignmentSolution {
        List<TruckInstance> fleet;
        double totalEnergy;
        double totalOutboundTime;
        double totalReturnTime;
        double totalChargeTime;
        double totalTime;
        double totalCarbon;
        double weightedScore;
        boolean feasible;
        String failReason = "";
        Map<String, RouteResult> truckRoutes = new HashMap<>();

        public AssignmentSolution(List<TruckInstance> fleet) {
            this.fleet = new ArrayList<>();
            for (TruckInstance t : fleet) this.fleet.add(t.copy());
            this.feasible = true;
        }
    }

    // =============================================================
    // 2. MODÜL: LİNEER YOL MODELİ - GERÇEKÇİ HESAPLAMA (DÜZELTİLMİŞ)
    // =============================================================

    private static RouteResult simulateRealisticRoute(
            TruckInstance truck, 
            List<LocationPoint> allStations,
            List<DeliveryOrder> allDeliveries) {

        RouteResult result = new RouteResult();
        
        // Kamyonun gideceği teslimat noktaları (sadece max noktayı bulmak için)
        Set<Integer> visitedKm = new HashSet<>();
        for (DeliveryOrder order : truck.assignedOrders) {
            visitedKm.add(order.km);
        }
        
        if (visitedKm.isEmpty()) return result;
        
        int maxDestKm = Collections.max(visitedKm);
        double currentBattery = truck.type.batteryCapacity;
        
        // TEMEL HIZ (Baz Hız)
        final double BASE_SPEED_KMH = 70.0;
        
        // Şehirleri km sırasına göre diz (Trafik segmentlerini belirlemek için)
        List<DeliveryOrder> sortedDeliveries = new ArrayList<>(allDeliveries);
        sortedDeliveries.sort(Comparator.comparingInt(o -> o.km));

        // ═════════════════════════════════════════════════════════
        // GİDİŞ YOLU (OUTBOUND)
        // ═════════════════════════════════════════════════════════
        
        result.segmentLog.add(">>> GİDİŞ YOLU <<<");
        
        // Tüm kritik noktaları (Depo, İstasyonlar, Şehirler) km sırasına diz
        List<Integer> allKm = new ArrayList<>();
        allKm.add(0); // Start
        for (LocationPoint st : allStations) {
            if (st.km <= maxDestKm && st.km > 0) allKm.add(st.km);
        }
        // Yol üstündeki tüm şehir noktalarını ekle (referans noktaları olarak)
        for (DeliveryOrder order : sortedDeliveries) {
            if (order.km <= maxDestKm && !allKm.contains(order.km)) {
                allKm.add(order.km);
            }
        }
        Collections.sort(allKm);
        
        // Segment segment ilerle - GİDİŞ
        for (int i = 0; i < allKm.size() - 1; i++) {
            int fromKm = allKm.get(i);
            int toKm = allKm.get(i + 1);
            double dist = toKm - fromKm;
            
            // TRAFİK HESABI: Segmentin hangi ana yol bloğunda olduğunu bul
            double traffic = getSegmentTraffic(fromKm, toKm, sortedDeliveries);
            
            // HIZ HESABI (Trafik hızı düşürür)
            double effectiveSpeed = BASE_SPEED_KMH / traffic;
            
            // LOGLAMA
            result.segmentLog.add(String.format("  %d→%d km: %.1f kWh | Hız: %.0f km/s [Trafik: %.1fx]",
                    fromKm, toKm, dist * truck.type.consumption * traffic, effectiveSpeed, traffic));
            
            // HESAPLAMA
            double energyCost = dist * truck.type.consumption * traffic;
            currentBattery -= energyCost;
            result.outboundEnergy += energyCost;
            
            // SÜRE: Mesafe / Gerçek Hız
            result.outboundDriveTime += (dist / effectiveSpeed);
            
            // Batarya kontrolü
            if (currentBattery < 0) {
                result.success = false;
                result.failPoint = String.format("Gidiş %d km", toKm);
                return result;
            }
            
            // İstasyon kontrolü ve şarj - GİDİŞTE
            LocationPoint station = findStation(allStations, toKm);
            if (station != null && toKm < maxDestKm) {
                double futureNeedsOut = calculateFutureNeedsOutbound(
                        truck, toKm, allKm, sortedDeliveries, maxDestKm);
                double futureNeedsReturn = calculateFutureNeedsReturn(
                        truck, maxDestKm, allKm, sortedDeliveries); // Dönüş ihtiyaçları
                double totalFutureNeeds = futureNeedsOut + futureNeedsReturn;
                
                if (currentBattery < totalFutureNeeds) {
                    double deficit = totalFutureNeeds - currentBattery;
                    double chargeAmount = Math.min(deficit * 1.10, // %10 güvenlik payı
                            truck.type.batteryCapacity - currentBattery);
                    
                    if (chargeAmount > 0) {
                        double chargeTimeHere = chargeAmount / station.chargeSpeed;
                        currentBattery += chargeAmount;
                        result.outboundChargeTime += chargeTimeHere;
                        
                        result.chargeLog.add(String.format("  ⚡ %s (%d km): +%.0f kWh (%.0f dk) [GİDİŞ]",
                                station.name, station.km, chargeAmount, chargeTimeHere * 60));
                    }
                }
            }
        }
        
        result.outboundTotalTime = result.outboundDriveTime + result.outboundChargeTime;
        
        // ═════════════════════════════════════════════════════════
        // DÖNÜŞ YOLU (RETURN) - SİMETRİK TRAFİK
        // ═════════════════════════════════════════════════════════
        
        result.segmentLog.add("\n>>> DÖNÜŞ YOLU <<<");
        
        // Dönüşte aynı yolun tersi
        List<Integer> returnKm = new ArrayList<>(allKm);
        Collections.reverse(returnKm);
        
        for (int i = 0; i < returnKm.size() - 1; i++) {
            int fromKm = returnKm.get(i);
            int toKm = returnKm.get(i + 1);
            double dist = fromKm - toKm; // Mesafe pozitif
            
            // DÖNÜŞ TRAFİĞİ - Simetrik Mantık
            // Gidişteki trafik (yol segmenti trafiği) dönüşte de aynıdır.
            double traffic = getSegmentTraffic(toKm, fromKm, sortedDeliveries); 
            
            // DÖNÜŞ HIZI
            double effectiveSpeed = BASE_SPEED_KMH / traffic;
            
            // LOGLAMA (Dönüş)
            result.segmentLog.add(String.format("  %d→%d km: %.1f kWh | Hız: %.0f km/s [Trafik: %.1fx]",
                    fromKm, toKm, dist * truck.type.consumption * traffic, effectiveSpeed, traffic));
            
            double energyCost = dist * truck.type.consumption * traffic;
            currentBattery -= energyCost;
            result.returnEnergy += energyCost;
            
            // SÜRE: Mesafe / Gerçek Hız
            result.returnDriveTime += (dist / effectiveSpeed);
            
            // Batarya kontrolü
            if (currentBattery < 0) {
                result.success = false;
                result.failPoint = String.format("Dönüş %d km", toKm);
                return result;
            }
            
            // İstasyon kontrolü (dönüşte de şarj olabilir)
            LocationPoint station = findStation(allStations, toKm);
            if (station != null && toKm > 0) {
                // Kalan yolu hesapla (toKm -> 0)
                double futureNeedsReturn = calculateFutureNeedsReturn(
                        truck, toKm, allKm, sortedDeliveries);
                
                if (currentBattery < futureNeedsReturn) {
                    double deficit = futureNeedsReturn - currentBattery;
                    double chargeAmount = Math.min(deficit * 1.10,
                            truck.type.batteryCapacity - currentBattery);
                    
                    if (chargeAmount > 0) {
                        double chargeTimeHere = chargeAmount / station.chargeSpeed;
                        currentBattery += chargeAmount;
                        result.returnChargeTime += chargeTimeHere;
                        
                        result.chargeLog.add(String.format("  ⚡ %s (%d km): +%.0f kWh (%.0f dk) [DÖNÜŞ]",
                                station.name, station.km, chargeAmount, chargeTimeHere * 60));
                    }
                }
            }
        }
        
        result.returnTotalTime = result.returnDriveTime + result.returnChargeTime;
        result.totalEnergy = result.outboundEnergy + result.returnEnergy;
        result.totalTime = result.outboundTotalTime + result.returnTotalTime;
        
        return result;
    }

    // YENİ: Segment Trafik Belirleyici
    private static double getSegmentTraffic(int fromKm, int toKm, List<DeliveryOrder> sortedOrders) {
        int maxSegKm = Math.max(fromKm, toKm);
        
        // Segmentin hangi ana blokta kaldığını bul.
        // Örn: 0-120 (A Bloğu), 120-180 (B Bloğu), 180-240 (C Bloğu), 240-300 (D Bloğu)
        // maxSegKm, segmentin "ileri" ucu. Bu ucun hangi şehir sınırında olduğuna bak.
        
        for (DeliveryOrder order : sortedOrders) {
            if (maxSegKm <= order.km) {
                return order.trafficFactor;
            }
        }
        return 1.0; // Eğer tanımlı şehirlerin ötesindeyse (olası değil ama)
    }

    private static String getOrderNameAtKm(List<DeliveryOrder> orders, int km) {
        for (DeliveryOrder order : orders) {
            if (order.km == km) return order.name;
        }
        return "?";
    }

    private static LocationPoint findStation(List<LocationPoint> stations, int km) {
        for (LocationPoint st : stations) {
            if (st.km == km) return st;
        }
        return null;
    }

    private static double calculateFutureNeedsOutbound(
            TruckInstance truck, int currentKm, List<Integer> allKm,
            List<DeliveryOrder> sortedOrders, int maxDestKm) {
        
        double sum = 0;
        for (int i = 0; i < allKm.size() - 1; i++) {
            if (allKm.get(i) <= currentKm) continue;
            if (allKm.get(i) > maxDestKm) break;
            
            int fromKm = allKm.get(i);
            int toKm = allKm.get(i + 1);
            double dist = toKm - fromKm;
            double traffic = getSegmentTraffic(fromKm, toKm, sortedOrders);
            
            sum += dist * truck.type.consumption * traffic;
        }
        return sum;
    }

    private static double calculateFutureNeedsReturn(
            TruckInstance truck, int fromKm, 
            List<Integer> allKm, List<DeliveryOrder> sortedOrders) {
        
        double sum = 0;
        // Listeyi bul ve geriye doğru topla
        int startIndex = allKm.indexOf(fromKm);
        if (startIndex == -1) return 0; // Hata durumu

        for (int i = startIndex; i > 0; i--) {
            int segEnd = allKm.get(i);
            int segStart = allKm.get(i-1);
            double dist = segEnd - segStart;
            double traffic = getSegmentTraffic(segStart, segEnd, sortedOrders);
            
            sum += dist * truck.type.consumption * traffic;
        }
        return sum;
    }

    // =============================================================
    // 3. MODÜL: ATAMA VE OPTİMİZASYON
    // =============================================================

    private static AssignmentSolution tryAssignment(
            List<TruckType> fleetTypes, 
            List<DeliveryOrder> orders,
            List<LocationPoint> stations) {

        List<TruckInstance> fleet = new ArrayList<>();
        for (TruckType t : fleetTypes) fleet.add(new TruckInstance(t));

        AssignmentSolution solution = new AssignmentSolution(fleet);

        // Greedy atama
        for (DeliveryOrder order : orders) {
            boolean loaded = false;
            for (TruckInstance truck : fleet) {
                if (truck.canLoad(order.weight)) {
                    truck.loadOrder(order);
                    loaded = true;
                    break;
                }
            }
            if (!loaded) {
                solution.feasible = false;
                solution.failReason = "Kapasite yetersiz: " + order.name;
                return solution;
            }
        }

        // Her kamyon için gerçekçi rota simülasyonu
        solution.totalEnergy = 0;
        solution.totalOutboundTime = 0;
        solution.totalReturnTime = 0;
        solution.totalChargeTime = 0;

        for (TruckInstance truck : fleet) {
            if (truck.assignedOrders.isEmpty()) continue;

            RouteResult route = simulateRealisticRoute(truck, stations, orders); // orders -> allDeliveries

            if (!route.success) {
                solution.feasible = false;
                solution.failReason = truck.type.id + " - " + route.failPoint;
                return solution;
            }

            solution.totalEnergy += route.totalEnergy;
            solution.totalOutboundTime += route.outboundTotalTime;
            solution.totalReturnTime += route.returnTotalTime;
            solution.totalChargeTime += (route.outboundChargeTime + route.returnChargeTime);
            solution.truckRoutes.put(truck.type.id, route);
        }

        solution.totalTime = solution.totalOutboundTime + solution.totalReturnTime;

        // Karbon hesabı
        double CO2_PER_KWH = 0.5;
        solution.totalCarbon = solution.totalEnergy * CO2_PER_KWH;

        // Ağırlıklı skor
        solution.weightedScore = 
            (solution.totalEnergy * 0.4) +
            (solution.totalTime * 100 * 0.4) +
            (solution.totalCarbon * 0.2);

        solution.fleet = fleet;
        return solution;
    }

    // =============================================================
    // 4. MODÜL: POWER SET FİLO OPTİMİZASYONU
    // =============================================================

    public static AssignmentSolution findOptimalSolution(
            List<TruckType> garage, 
            List<DeliveryOrder> orders,
            List<LocationPoint> stations) {

        System.out.println("═══════════════════════════════════════════════════");
        System.out.println("🚀 GERÇEKÇİ LOJİSTİK SİSTEMİ - SİMETRİK TRAFİK");
        System.out.println("═══════════════════════════════════════════════════\n");

        int totalWeight = orders.stream().mapToInt(o -> o.weight).sum();
        List<AssignmentSolution> allSolutions = new ArrayList<>();

        // Power Set
        int n = garage.size();
        for (int i = 1; i < (1 << n); i++) {
            List<TruckType> candidateFleet = new ArrayList<>();
            int totalCapacity = 0;

            for (int j = 0; j < n; j++) {
                if ((i & (1 << j)) > 0) {
                    candidateFleet.add(garage.get(j));
                    totalCapacity += garage.get(j).maxLoad;
                }
            }

            if (totalCapacity >= totalWeight) {
                // Birkaç sipariş sıralaması dene
                List<List<DeliveryOrder>> permutations = new ArrayList<>();
                permutations.add(new ArrayList<>(orders));
                
                List<DeliveryOrder> sorted = new ArrayList<>(orders);
                sorted.sort((a, b) -> b.km - a.km);
                permutations.add(sorted);

                for (List<DeliveryOrder> perm : permutations) {
                    AssignmentSolution sol = tryAssignment(candidateFleet, perm, stations);
                    if (sol.feasible) {
                        allSolutions.add(sol);
                    }
                }
            }
        }

        if (allSolutions.isEmpty()) {
            System.out.println("❌ Uygun çözüm bulunamadı!");
            return null;
        }

        allSolutions.sort(Comparator.comparingDouble(s -> s.weightedScore));
        return allSolutions.get(0);
    }

    // =============================================================
    // 5. MODÜL: KARŞILAŞTIRMALI RAPOR
    // =============================================================

    public static void generateComparisonReport(
            AssignmentSolution realisticSolution,
            List<DeliveryOrder> orders) {

        System.out.println("\n═══════════════════════════════════════════════════");
        System.out.println("📊 KARŞILAŞTIRMALI PERFORMANS RAPORU");
        System.out.println("═══════════════════════════════════════════════════\n");

        double totalLoad = orders.stream().mapToInt(o -> o.weight).sum();
        double totalTonKm = orders.stream()
                .mapToDouble(o -> o.weight * o.km).sum();

        // Gerçekçi Model Sonuçları
        ComparisonResult realistic = new ComparisonResult("GERÇEKÇİ (Simetrik Trafik)");
        realistic.energy = realisticSolution.totalEnergy;
        realistic.time = realisticSolution.totalTime;
        realistic.carbon = realisticSolution.totalCarbon;
        realistic.kveSimple = totalLoad / realistic.carbon;
        realistic.kveLogistics = totalTonKm / realistic.carbon;

        // Basitleştirilmiş Model (Sadece Ana Yol)
        ComparisonResult simple = new ComparisonResult("BASİT MODEL (Trafiksiz)");
        simple.energy = calculateSimpleModel(realisticSolution.fleet);
        simple.carbon = simple.energy * 0.5;
        simple.time = simple.energy / 70.0; // Yaklaşık
        simple.kveSimple = totalLoad / simple.carbon;
        simple.kveLogistics = totalTonKm / simple.carbon;

        // Tablo
        System.out.println("─────────────────────────────────────────────────────────────────────────────────────────");
        System.out.println("Yöntem                    | Enerji  | Süre   | Karbon  | KVE (Basit) | KVE (Lojistik)");
        System.out.println("─────────────────────────────────────────────────────────────────────────────────────────");
        System.out.println(simple);
        System.out.println(realistic);
        System.out.println("─────────────────────────────────────────────────────────────────────────────────────────");

        // Farklar
        double energyDiff = ((realistic.energy - simple.energy) / simple.energy) * 100;
        double timeDiff = ((realistic.time - simple.time) / simple.time) * 100;

        System.out.println("\n📈 FARK ANALİZİ:");
        System.out.printf("  • Enerji Farkı: %+.1f%% (%s kWh)%n", 
                energyDiff, energyDiff > 0 ? "daha fazla" : "daha az");
        System.out.printf("  • Süre Farkı: %+.1f%% (%s saat)%n", 
                timeDiff, timeDiff > 0 ? "daha uzun" : "daha kısa");
        
        System.out.println("\n💡 HIZ VE TRAFİK ETKİSİ:");
        System.out.println("   - Trafik hem gidiş hem dönüş rotasında mevcuttur (Simetrik).");
        System.out.println("   - İstasyonlar yol üstündedir, istasyonlara giriş-çıkış da ana yol trafiğine dahildir.");
    }

    private static double calculateSimpleModel(List<TruckInstance> fleet) {
        double total = 0;
        for (TruckInstance truck : fleet) {
            if (truck.assignedOrders.isEmpty()) continue;
            int maxKm = truck.assignedOrders.stream().mapToInt(o -> o.km).max().orElse(0);
            total += maxKm * 2 * truck.type.consumption; // Gidiş-dönüş, trafik yok
        }
        return total;
    }

    // =============================================================
    // 6. MODÜL: DETAYLI RAPOR
    // =============================================================

    public static void printDetailedReport(AssignmentSolution solution, List<DeliveryOrder> orders) {
        System.out.println("\n═══════════════════════════════════════════════════");
        System.out.println("🏆 OPTİMAL ÇÖZÜM DETAYLARI");
        System.out.println("═══════════════════════════════════════════════════\n");

        double totalLoad = orders.stream().mapToInt(o -> o.weight).sum();
        double totalTonKm = orders.stream().mapToDouble(o -> o.weight * o.km).sum();

        System.out.printf("Filo: %s%n", solution.fleet.stream()
                .map(t -> t.type.id).collect(Collectors.joining(", ")));
        System.out.printf("Toplam Yük: %.0f ton%n", totalLoad);
        System.out.printf("Toplam Ton-km: %.0f ton-km%n", totalTonKm);
        System.out.println();
        System.out.printf("⚡ Toplam Enerji: %.1f kWh%n", solution.totalEnergy);
        System.out.println();
        System.out.printf("⏱️  Toplam Süre: %.2f saat%n", solution.totalTime);
        System.out.println();
        System.out.printf("📍 GİDİŞ: %.2f saat%n", solution.totalOutboundTime);
        System.out.printf("   ├─ Sürüş: %.2f saat%n", solution.totalOutboundTime - solution.totalChargeTime * 0.6); // Orantısal şarj
        System.out.println();
        System.out.printf("📍 DÖNÜŞ: %.2f saat%n", solution.totalReturnTime);
        System.out.printf("   ├─ Sürüş: %.2f saat%n", solution.totalReturnTime - solution.totalChargeTime * 0.4);
        System.out.println();
        System.out.printf("💡 Toplam Şarj Süreleri: %.2f saat%n", solution.totalChargeTime);
        System.out.println();
        System.out.printf("🌍 Karbon Emisyonu: %.1f kg CO₂%n", solution.totalCarbon);
        System.out.printf("📊 KVE (Basit): %.3f ton/kg CO₂%n", totalLoad / solution.totalCarbon);
        System.out.printf("📊 KVE (Lojistik): %.2f ton-km/kg CO₂%n", totalTonKm / solution.totalCarbon);

        // Her kamyon için detay
        System.out.println("\n─────────────────────────────────────────────────");
        System.out.println("KAMYON DETAYLARI:");
        System.out.println("─────────────────────────────────────────────────");

        for (TruckInstance truck : solution.fleet) {
            if (truck.assignedOrders.isEmpty()) continue;

            RouteResult route = solution.truckRoutes.get(truck.type.id);

            System.out.printf("\n🚛 %s (%.0f kWh, %d ton)%n", 
                    truck.type.id, truck.type.batteryCapacity, truck.type.maxLoad);
            
            System.out.println("  Yükler:");
            for (DeliveryOrder o : truck.assignedOrders) {
                System.out.printf("    • %s: %d ton (%d km) [Trafik: %.1fx]%n",
                        o.name, o.weight, o.km, o.trafficFactor);
            }

            System.out.printf("  Enerji: %.1f kWh (Gidiş: %.1f | Dönüş: %.1f)%n",
                    route.totalEnergy, route.outboundEnergy, route.returnEnergy);
            System.out.println("  Süre Dağılımı:");
            System.out.printf("    📍 GİDİŞ: %.2f saat%n", route.outboundTotalTime);
            System.out.printf("      ├─ Sürüş: %.2f saat%n", route.outboundDriveTime);
            System.out.printf("      └─ Şarj: %.2f saat%n", route.outboundChargeTime);
            System.out.printf("    📍 DÖNÜŞ: %.2f saat%n", route.returnTotalTime);
            System.out.printf("      ├─ Sürüş: %.2f saat%n", route.returnDriveTime);
            System.out.printf("      └─ Şarj: %.2f saat%n", route.returnChargeTime);
            System.out.printf("    💡 TOPLAM: %.2f saat%n", route.totalTime);

            if (!route.chargeLog.isEmpty()) {
                System.out.println("  Şarj İşlemleri:");
                for (String log : route.chargeLog) {
                    System.out.println("    " + log);
                }
            }

            System.out.println("  Segment Detayları:");
            for (String seg : route.segmentLog) {
                System.out.println("    " + seg);
            }
        }
    }

    // =============================================================
    // MAIN
    // =============================================================

    public static void main(String[] args) {

        // GARAJ
        List<TruckType> garage = new ArrayList<>();
        garage.add(new TruckType("K1", 400, 1.2, 10));
        garage.add(new TruckType("K2", 350, 1.0, 8));
        garage.add(new TruckType("K3", 500, 1.5, 12));

        // SİPARİŞLER (Trafik katsayıları dahil)
        List<DeliveryOrder> orders = new ArrayList<>();
        orders.add(new DeliveryOrder("A", 120, 4, 1.1));
        orders.add(new DeliveryOrder("B", 180, 6, 1.3));
        orders.add(new DeliveryOrder("C", 240, 3, 0.9));
        orders.add(new DeliveryOrder("D", 300, 5, 1.2));

        // İSTASYONLAR (Sadece ana yol üzerindekiler)
        List<LocationPoint> stations = new ArrayList<>();
        stations.add(new LocationPoint("S1", 100, "STATION", 100));
        stations.add(new LocationPoint("S2", 200, "STATION", 80));
        stations.add(new LocationPoint("S3", 260, "STATION", 120));

        // Optimal çözümü bul
        AssignmentSolution optimal = findOptimalSolution(garage, orders, stations);

        if (optimal != null) {
            printDetailedReport(optimal, orders);
            generateComparisonReport(optimal, orders);
        }

        System.out.println("\n═══════════════════════════════════════════════════");
        System.out.println("✅ TRAFİK HATASI DÜZELTİLMİŞ ANALİZ TAMAMLANDI");
        System.out.println("═══════════════════════════════════════════════════");
    }
}