/*
 * Decompiled with CFR.
 */
package de.vw.mib.asl.internal.car.bordcomputer;

import de.vw.mib.asl.api.car.bordcomputer.BordComputerService;
import de.vw.mib.asl.api.car.bordcomputer.BordComputerServiceListener;
import de.vw.mib.asl.api.car.logger.CarLogger;
import de.vw.mib.asl.car.persistence.CarOffroad;
import de.vw.mib.asl.car.persistence.CarPersistenceServiceImpl;
import de.vw.mib.asl.carearly.persistence.CarEarly;
import de.vw.mib.asl.carearly.persistence.CarEarlyPersistenceServiceImpl;
import de.vw.mib.asl.framework.api.dsiproxy.DSIProxy;
import de.vw.mib.asl.framework.api.dsiproxy.DSIProxyFactory;
import de.vw.mib.asl.framework.internal.framework.AbstractASLTarget;
import de.vw.mib.asl.framework.internal.framework.ServiceManager;
import de.vw.mib.asl.internal.car.ASLCarContainer;
import de.vw.mib.asl.internal.car.ASLCarUtil;
import de.vw.mib.asl.internal.car.bordcomputer.arrays.consumer.ConsumerController;
import de.vw.mib.asl.internal.car.bordcomputer.arrays.consumerlistcommon.ConsumerListContext;
import de.vw.mib.asl.internal.car.bordcomputer.arrays.consumerlistcommon.ConsumerListController;
import de.vw.mib.asl.internal.car.bordcomputer.arrays.consumerlistconsumption.ConsumerListConsumptionController;
import de.vw.mib.asl.internal.car.bordcomputer.transformer.CarBCMenuValueHolder;
import de.vw.mib.asl.internal.car.framework.services.ServiceFactory;
import de.vw.mib.asl.internal.list.impl.GenericASLList;
import de.vw.mib.genericevents.EventGeneric;
import de.vw.mib.genericevents.GenericEvents;
import de.vw.mib.genericevents.GenericEventException;
import de.vw.mib.genericevents.Target;
import generated.de.vw.mib.asl.internal.ListManager;
import generated.de.vw.mib.asl.internal.car.bordcomputer.transformer.CarBordComputerEcoComfortConsumptionCollector;
import generated.de.vw.mib.asl.internal.car.transformer.CarCompassInfoCollector;
import java.util.ArrayList;
import org.dsi.ifc.base.DSIListener;
import org.dsi.ifc.careco.BCmEConsumerList;
import org.dsi.ifc.careco.BCmEConsumerListConsumptionRA0;
import org.dsi.ifc.careco.BCmEConsumerListConsumptionRA1;
import org.dsi.ifc.careco.BCmEListUpdateInfo;
import org.dsi.ifc.careco.BCmEViewOptions;
import org.dsi.ifc.careco.DSICarEco;
import org.dsi.ifc.carkombi.BCCycleGeneralData;
import org.dsi.ifc.carkombi.BCLongTermGeneralData;
import org.dsi.ifc.carkombi.BCMenueConfiguration;
import org.dsi.ifc.carkombi.BCShortTermGeneralData;
import org.dsi.ifc.carkombi.BCTankLevel;
import org.dsi.ifc.carkombi.BCViewOptions;
import org.dsi.ifc.carkombi.DSICarKombi;
import org.dsi.ifc.carkombi.DSICarKombiListener;
import org.dsi.ifc.carkombi.HUDContent;
import org.dsi.ifc.cartimeunitslanguage.DSICarTimeUnitsLanguage;
import org.dsi.ifc.cartimeunitslanguage.DSICarTimeUnitsLanguageListener;
import org.dsi.ifc.carvehiclestates.DSICarVehicleStates;
import org.dsi.ifc.carvehiclestates.DynamicVehicleInfoHighFrequent;
import org.dsi.ifc.carvehiclestates.DynamicVehicleInfoHighFrequentViewOptions;
import org.dsi.ifc.global.CarBCConsumption;
import org.dsi.ifc.global.CarBCCurrentRange;
import org.dsi.ifc.global.CarBCDistance;
import org.dsi.ifc.global.CarBCSpeed;
import org.dsi.ifc.global.CarBCTemperature;
import org.dsi.ifc.global.CarBCTime;
import org.dsi.ifc.global.CarViewOption;

public class ASLCarBordComputerHsmTarget
extends AbstractASLTarget
implements ConsumerListContext,
CarLogger,
BordComputerService {
    private static final int TEMPERATURE_FAHRENHEIT_OIL_MAX = 0;
    private static final int TEMPERATURE_FAHRENHEIT_OIL_MIN = 0;
    private static final int TEMPERATURE_FAHRENHEIT_COOLANT_MAX = 0;
    private static final int TEMPERATURE_FAHRENHEIT_COOLANT_MIN = 0;
    private static final int TEMPERATURE_CELCIUS_OIL_MAX = 0;
    private static final int TEMPERATURE_CELCIUS_OIL_MIN = 0;
    private static final int TEMPERATURE_CELCIUS_COOLANT_MAX = 0;
    private static final int TEMPERATURE_CELCIUS_COOLANT_MIN = 0;
    private static final int STEERING_WHEEL_DIVISION_FACTOR = 0;
    private DSICarKombi dsiCarKombi;
    private DSICarKombiListener dsiCarkombiListener;
    private DSICarEco dsiCarEco;
    private DSICarVehicleStates dsiCarVehicleState;
    private DSICarTimeUnitsLanguage dsiCarTimeUnitsLanguage;
    private DSICarTimeUnitsLanguageListener dsiCarTimeUnitsLanguageListener;
    private DSIListener dsiEcoListener;
    private DSIListener dsiCarVehicleStateListener;
    private static int MAX_VALUE_INT_BC;
    private static double MAX_VALUE_DOUBLE_BC;
    private Boolean[] toggleDisplayConfiguration;
    private static final int BC_MENUE_ALL = 0;
    private static final int BC_MENUE_SHORT = 0;
    private static final int BC_MENUE_LONG_TERM = 0;
    private CarBordComputerEcoComfortConsumptionCollector consumptionValues;
    private CarBordComputerEcoComfortConsumptionCollector[] consumptionValueHMI;
    private BCMenueConfiguration bcConfiguration;
    private boolean currentFuelConsumption = false;
    private boolean averageFuelConsumption = false;
    private boolean refuelAmount = false;
    private boolean ecoComfort = false;
    private boolean ecoLifeTips = false;
    private boolean rideTime = false;
    private boolean rideDistance = false;
    private boolean averageSpeed = false;
    private boolean digitalSpeed = false;
    private boolean speedWarn = false;
    private boolean oilTemp = false;
    private boolean towBarLoad = false;
    private boolean tempCoolAgent = false;
    private boolean displaySignAssist = false;
    private static final int SLOT_NUMBER_P0_BEFORE_DOT = 0;
    private static final int SLOT_NUMBER_P1_AFTER_DOT = 0;
    private static final int PRECISION = 0;
    private CarBCMenuValueHolder[] BCMENU1_COLLECTOR;
    private CarBCMenuValueHolder[] BCMENU2_COLLECTOR;
    private CarBCMenuValueHolder[] BCMENU3_COLLECTOR;
    private CarBCMenuValueHolder[] BCMENU1_BI_COLLECTOR;
    private CarBCMenuValueHolder[] BCMENU2_BI_COLLECTOR;
    private CarBCMenuValueHolder[] BCMENU3_BI_COLLECTOR;
    private ArrayList BCMENU1_COLLECTOR_CLIENT;
    private ArrayList BCMENU2_COLLECTOR_CLIENT;
    private ArrayList BCMENU3_COLLECTOR_CLIENT;
    private Boolean[] CURRENTDISPLAYCONFIGURATION;
    private int HUD_BRIGTHNESS_VALUE;
    private int duration;
    private Boolean[] hudContent;
    private HUDContent currentContent;
    private CarBCCurrentRange primaryEngine;
    private CarBCCurrentRange secondaryEngine;
    private boolean isRegistered = false;
    private int colourDesign;
    private boolean startUp;
    private BCCycleGeneralData data;
    private int currentDsiWheelAngle;
    private boolean dynamicVehicleInfoHighFrequentNotificationSet;
    private ConsumerController _consumerListController;
    private ConsumerListConsumptionController _consumerListConsuptionController;
    private int currentAstaState = 0;
    private int tankLevel1 = 100;
    private int tankLevel2 = 100;
    BCViewOptions bcViewOptions;
    private int currentDistanceUnit = 1;
    private int currentMaxConsuptionValue = -1;
    private int currentConsumptionQuanto = 50;
    private int lowerBound = 0;
    private int upperBound = 0;
    private int currentConsumptionUnit = -1;
    private int oldConsumptionValue = 0;
    private int currentConsumptionMaxValue = -1;
    DSIProxy dsiProxy = DSIProxyFactory.getDSIProxyAPI().getDSIProxy();
    private int currentSteeringWheelAngle;
    private boolean dsiOilNotificationDone;
    private boolean dsiCoolantNotificationDone;
    private boolean tankLevel1Available;
    private int primaryEngineType;
    private int secondaryEngineType;
    static /* synthetic */ Class class$org$dsi$ifc$carkombi$DSICarKombi;
    static /* synthetic */ Class class$org$dsi$ifc$carkombi$DSICarKombiListener;
    static /* synthetic */ Class class$org$dsi$ifc$cartimeunitslanguage$DSICarTimeUnitsLanguage;
    static /* synthetic */ Class class$org$dsi$ifc$cartimeunitslanguage$DSICarTimeUnitsLanguageListener;
    static /* synthetic */ Class class$org$dsi$ifc$careco$DSICarEcoListener;
    static /* synthetic */ Class class$org$dsi$ifc$careco$DSICarEco;
    static /* synthetic */ Class class$org$dsi$ifc$carvehiclestates$DSICarVehicleStates;
    static /* synthetic */ Class class$org$dsi$ifc$carvehiclestates$DSICarVehicleStatesListener;
    static /* synthetic */ Class class$de$vw$mib$asl$api$car$bordcomputer$BordComputerService;
    static /* synthetic */ Class class$de$vw$mib$asl$api$car$bordcomputer$BordComputerServiceListener;

    public ASLCarBordComputerHsmTarget(GenericEvents genericEvents, String string) throws Exception {
        super((GenericEvents)genericEvents, (String)string);
    }

    public int getSubClassifier() {
        return 16777216;
    }

    public int getDefaultTargetId() {
        return 1200011;
    }

    private void registerOnModelEvents() {
        this.addObservers((int[])new int[]{1073745192, 1073744867, 1073744868, 1073745209, 1073745135, 1073745136, 1073744870, 1073745242, 1073745237, 3400023, 2100013, 1073745134});
    }

    private void registerOnKombi() {
        this.dsiCarKombi = (DSICarKombi)ASLCarContainer.getInstance().getDSIProxy().getService((Target)this, (Class)(class$org$dsi$ifc$carkombi$DSICarKombi == null ? (class$org$dsi$ifc$carkombi$DSICarKombi = ASLCarBordComputerHsmTarget.class$((String)"org.dsi.ifc.carkombi.DSICarKombi")) : class$org$dsi$ifc$carkombi$DSICarKombi));
        this.dsiCarkombiListener = (DSICarKombiListener)ASLCarContainer.getInstance().getAdapterFactory().createDSIListenerMethodAdapter((Target)this, (Class)(class$org$dsi$ifc$carkombi$DSICarKombiListener == null ? (class$org$dsi$ifc$carkombi$DSICarKombiListener = ASLCarBordComputerHsmTarget.class$((String)"org.dsi.ifc.carkombi.DSICarKombiListener")) : class$org$dsi$ifc$carkombi$DSICarKombiListener));
        this.dsiCarKombi.setNotification((int[])new int[]{4, 11, 12, 13, 14, 15, 16, 17, 18, 19, 27, 28, 29, 8, 9, 30, 94, 31, 22, 21, 42, 43, 39, 40, 23, 24, 81}, (DSIListener)this.dsiCarkombiListener);
    }

    private void registerOnTimeUnitsLanguage() {
        this.dsiCarTimeUnitsLanguage = (DSICarTimeUnitsLanguage)ASLCarContainer.getInstance().getDSIProxy().getService((Target)this, (Class)(class$org$dsi$ifc$cartimeunitslanguage$DSICarTimeUnitsLanguage == null ? (class$org$dsi$ifc$cartimeunitslanguage$DSICarTimeUnitsLanguage = ASLCarBordComputerHsmTarget.class$((String)"org.dsi.ifc.cartimeunitslanguage.DSICarTimeUnitsLanguage")) : class$org$dsi$ifc$cartimeunitslanguage$DSICarTimeUnitsLanguage));
        this.dsiCarTimeUnitsLanguageListener = (DSICarTimeUnitsLanguageListener)ASLCarContainer.getInstance().getAdapterFactory().createDSIListenerMethodAdapter((Target)this, (Class)(class$org$dsi$ifc$cartimeunitslanguage$DSICarTimeUnitsLanguageListener == null ? (class$org$dsi$ifc$cartimeunitslanguage$DSICarTimeUnitsLanguageListener = ASLCarBordComputerHsmTarget.class$((String)"org.dsi.ifc.cartimeunitslanguage.DSICarTimeUnitsLanguageListener")) : class$org$dsi$ifc$cartimeunitslanguage$DSICarTimeUnitsLanguageListener));
        this.dsiCarTimeUnitsLanguage.setNotification((int[])new int[]{13}, (DSIListener)this.dsiCarTimeUnitsLanguageListener);
    }

    private void registerOnEcoViewOptions() {
        this.isRegistered = true;
        this.dsiCarEco.setNotification((int[])new int[]{1, 3}, (DSIListener)this.dsiEcoListener);
        ASLCarContainer.getInstance().getDSIProxy().addResponseListener((Target)this, (Class)(class$org$dsi$ifc$careco$DSICarEcoListener == null ? (class$org$dsi$ifc$careco$DSICarEcoListener = ASLCarBordComputerHsmTarget.class$((String)"org.dsi.ifc.careco.DSICarEcoListener")) : class$org$dsi$ifc$careco$DSICarEcoListener), (DSIListener)this.dsiEcoListener);
        ASLCarContainer.getInstance().getDSIProxy().addResponseListener((Target)this, (Class)(class$org$dsi$ifc$careco$DSICarEcoListener == null ? (class$org$dsi$ifc$careco$DSICarEcoListener = ASLCarBordComputerHsmTarget.class$((String)"org.dsi.ifc.careco.DSICarEcoListener")) : class$org$dsi$ifc$careco$DSICarEcoListener), (DSIListener)ASLCarContainer.getInstance().getAdapterFactory().createDSIListenerMethodAdapter((Target)this, (Class)(class$org$dsi$ifc$careco$DSICarEcoListener == null ? (class$org$dsi$ifc$careco$DSICarEcoListener = ASLCarBordComputerHsmTarget.class$((String)"org.dsi.ifc.careco.DSICarEcoListener")) : class$org$dsi$ifc$careco$DSICarEcoListener)));
    }

    private void registerOnEcoConsumersListConsumption() {
        this.dsiCarEco.setNotification((int[])new int[]{34, 40}, (DSIListener)this.dsiEcoListener);
    }

    private void registerOnEco() {
        this.dsiCarEco.setNotification((int[])new int[]{2, 39}, (DSIListener)this.dsiEcoListener);
    }

    public void gotEvent(EventGeneric eventGeneric) throws Exception {
        switch (eventGeneric.getReceiverEventId()) {
            case 106: {
                this.dsiCarEco = (DSICarEco)ASLCarContainer.getInstance().getDSIProxy().getService((Target)this, (Class)(class$org$dsi$ifc$careco$DSICarEco == null ? (class$org$dsi$ifc$careco$DSICarEco = ASLCarBordComputerHsmTarget.class$((String)"org.dsi.ifc.careco.DSICarEco")) : class$org$dsi$ifc$careco$DSICarEco));
                this.dsiCarVehicleState = (DSICarVehicleStates)ASLCarContainer.getInstance().getDSIProxy().getService((Target)this, (Class)(class$org$dsi$ifc$carvehiclestates$DSICarVehicleStates == null ? (class$org$dsi$ifc$carvehiclestates$DSICarVehicleStates = ASLCarBordComputerHsmTarget.class$((String)"org.dsi.ifc.carvehiclestates.DSICarVehicleStates")) : class$org$dsi$ifc$carvehiclestates$DSICarVehicleStates));
                this.dsiEcoListener = ASLCarContainer.getInstance().getAdapterFactory().createDSIListenerMethodAdapter((Target)this, (Class)(class$org$dsi$ifc$careco$DSICarEcoListener == null ? (class$org$dsi$ifc$careco$DSICarEcoListener = ASLCarBordComputerHsmTarget.class$((String)"org.dsi.ifc.careco.DSICarEcoListener")) : class$org$dsi$ifc$careco$DSICarEcoListener));
                this.dsiCarVehicleStateListener = ASLCarContainer.getInstance().getAdapterFactory().createDSIListenerMethodAdapter((Target)this, (Class)(class$org$dsi$ifc$carvehiclestates$DSICarVehicleStatesListener == null ? (class$org$dsi$ifc$carvehiclestates$DSICarVehicleStatesListener = ASLCarBordComputerHsmTarget.class$((String)"org.dsi.ifc.carvehiclestates.DSICarVehicleStatesListener")) : class$org$dsi$ifc$carvehiclestates$DSICarVehicleStatesListener));
                this.consumptionValues = new CarBordComputerEcoComfortConsumptionCollector();
                this.consumptionValueHMI = new CarBordComputerEcoComfortConsumptionCollector[]{this.consumptionValues};
                this.bcConfiguration = new BCMenueConfiguration();
                this.hudContent = new Boolean[11];
                this.currentContent = new HUDContent();
                this.primaryEngine = new CarBCCurrentRange();
                this.secondaryEngine = new CarBCCurrentRange();
                this.toggleDisplayConfiguration = new Boolean[14];
                this.registerOnModelEvents();
                this.registerOnKombi();
                this.registerOnVehicleDsi();
                this.registerOnTimeUnitsLanguage();
                this.initPrivateDPPropertyValues();
                ServiceFactory.getInstance().getServiceProviderRegistry().registerServiceProvider((Class)(class$de$vw$mib$asl$api$car$bordcomputer$BordComputerService == null ? (class$de$vw$mib$asl$api$car$bordcomputer$BordComputerService = ASLCarBordComputerHsmTarget.class$((String)"de.vw.mib.asl.api.car.bordcomputer.BordComputerService")) : class$de$vw$mib$asl$api$car$bordcomputer$BordComputerService), (Object)this);
                break;
            }
            case 2100013: {
                if (!eventGeneric.getBoolean((int)0)) break;
                this.info().append((String)"BC: ViewOptions Eco").append((boolean)this.isRegistered).log();
                if (this.isRegistered) break;
                this.registerOnEcoViewOptions();
                break;
            }
            case 1073745192: {
                if (this.isTraceEnabled()) {
                    this.trace().append((String)"toggle kombi display configuration");
                }
                this.toggleKombiDisplayConfiguration((int)eventGeneric.getInt((int)0));
                break;
            }
            case 1073744867: {
                if (this.isTraceEnabled()) {
                    this.trace().append((String)"ASL ACTION: resetBCMenue_1").log();
                }
                this.dsiCarKombi.resetBCMenue((int)1);
                break;
            }
            case 1073744868: {
                if (this.isTraceEnabled()) {
                    this.trace().append((String)"ASL ACTION: resetBCMenue_2").log();
                }
                this.dsiCarKombi.resetBCMenue((int)2);
                break;
            }
            case 1073745209: {
                if (this.isTraceEnabled()) {
                    this.trace().append((String)"ASL ACTION: reset trip counter").log();
                }
                this.dsiCarKombi.resetBCMenue((int)5);
                break;
            }
            case 1073745135: {
                this.settingUpHUDBrigthness((int)eventGeneric.getInt((int)0));
                break;
            }
            case 1073745136: {
                this.deIncreaseHUDBrightness((boolean)eventGeneric.getBoolean((int)0));
                break;
            }
            case 1073744870: {
                this.toggleHudConfiguration((int)eventGeneric.getInt((int)0));
                break;
            }
            case 1073745134: {
                this.setColorScheme((int)eventGeneric.getInt((int)0));
                break;
            }
            case 3400023: {
                ServiceManager.aslPropertyManager.valueChangedInteger((int)10443, (int)eventGeneric.getInt((int)0));
                break;
            }
            case 1073745242: {
                if (this.isTraceEnabled()) {
                    this.trace((String)"BC.SET_OFFROAD_DISPLAY_PERSISTENCE");
                }
                this.persistOffroadSetup((EventGeneric)eventGeneric);
                break;
            }
            case 1073745237: {
                if (this.isTraceEnabled()) {
                    this.trace((String)"BC.SET_LAST_PQ_VIEW_PERSISTENCE");
                }
                int n = eventGeneric.getInt((int)0);
                ServiceManager.aslPropertyManager.valueChangedInteger((int)10895, (int)n);
                CarEarly carEarly = CarEarlyPersistenceServiceImpl.getInstance().loadCarEarly();
                carEarly.setLastPqView((int)n);
                break;
            }
        }
    }

    private void registerOnVehicleDsi() {
        this.dsiCarVehicleState.setNotification((int[])new int[]{12}, (DSIListener)this.dsiCarVehicleStateListener);
    }

    private void toggleKombiDisplayConfiguration(int n) {
        Boolean[] booleanArray = this.CURRENTDISPLAYCONFIGURATION;
        this.currentFuelConsumption = booleanArray[0].booleanValue();
        this.averageFuelConsumption = booleanArray[1].booleanValue();
        this.refuelAmount = booleanArray[2].booleanValue();
        this.ecoComfort = booleanArray[3].booleanValue();
        this.ecoLifeTips = booleanArray[4].booleanValue();
        this.rideTime = booleanArray[5].booleanValue();
        this.rideDistance = booleanArray[6].booleanValue();
        this.averageSpeed = booleanArray[7].booleanValue();
        this.digitalSpeed = booleanArray[8].booleanValue();
        this.speedWarn = booleanArray[9].booleanValue();
        this.oilTemp = booleanArray[10].booleanValue();
        this.towBarLoad = booleanArray[11].booleanValue();
        this.tempCoolAgent = booleanArray[12].booleanValue();
        this.displaySignAssist = booleanArray[13].booleanValue();
        switch (n) {
            case 8: {
                this.digitalSpeed = !this.digitalSpeed;
                this.dsiCarKombi.setBCDigitalSpeed((boolean)this.digitalSpeed);
                break;
            }
            case 10: {
                this.oilTemp = !this.oilTemp;
                this.dsiCarKombi.setBCOilTemperature((boolean)this.oilTemp);
                break;
            }
            case 3: {
                this.ecoComfort = !this.ecoComfort;
                this.dsiCarKombi.setBCConsumerDisplay((boolean)this.ecoComfort);
                break;
            }
            case 4: {
                this.ecoLifeTips = !this.ecoLifeTips;
                this.dsiCarKombi.setBCLifeTipsDisplay((boolean)this.ecoLifeTips);
                break;
            }
            case 13: {
                this.displaySignAssist = !this.displaySignAssist;
                this.dsiCarKombi.setBCVzaMFA((boolean)this.displaySignAssist);
                break;
            }
            case 11: {
                this.towBarLoad = !this.towBarLoad;
                this.dsiCarKombi.setBCAstaMFA((boolean)this.towBarLoad);
                break;
            }
            default: {
                switch (n) {
                    case 0: {
                        this.currentFuelConsumption = !this.currentFuelConsumption;
                        break;
                    }
                    case 1: {
                        this.averageFuelConsumption = !this.averageFuelConsumption;
                        break;
                    }
                    case 2: {
                        this.refuelAmount = !this.refuelAmount;
                        break;
                    }
                    case 5: {
                        this.rideTime = !this.rideTime;
                        break;
                    }
                    case 6: {
                        this.rideDistance = !this.rideDistance;
                        break;
                    }
                    case 7: {
                        this.averageSpeed = !this.averageSpeed;
                        break;
                    }
                    case 9: {
                        this.speedWarn = !this.speedWarn;
                        break;
                    }
                    case 12: {
                        this.tempCoolAgent = !this.tempCoolAgent;
                        break;
                    }
                }
                this.bcConfiguration.currentConsumption = this.currentFuelConsumption;
                this.bcConfiguration.averageConsumption = this.averageFuelConsumption;
                this.bcConfiguration.refuelVolume = this.refuelAmount;
                this.bcConfiguration.drivenDistance = this.rideDistance;
                this.bcConfiguration.drivingTime = this.rideTime;
                this.bcConfiguration.averageSpeed = this.averageSpeed;
                this.bcConfiguration.speedWarningFIS = this.speedWarn;
                this.bcConfiguration.coolantTemp = this.tempCoolAgent;
                this.dsiCarKombi.setBCMenueConfig((BCMenueConfiguration)this.bcConfiguration, (int)0);
            }
        }
    }

    private void settingUpHUDBrigthness(int n) {
        this.dsiCarKombi.setHUDBrightness((byte)((byte)n));
    }

    private void deIncreaseHUDBrightness(boolean bl) {
        this.duration = ASLCarUtil.durationTimeMinMaxValue((boolean)bl, (int)this.HUD_BRIGTHNESS_VALUE, (int)5, (int)0, (int)100);
        if (this.duration != -1) {
            if (this.isTraceEnabled()) {
                this.trace().append((String)"modified hud brightness. Value: ").append((int)this.duration).log();
            }
            this.settingUpHUDBrigthness((int)this.duration);
        } else if (this.isTraceEnabled()) {
            this.trace().append((String)"Can not modified hud brightness. The duration is out of the range: ").append((int)this.duration).log();
        }
    }

    private void toggleHudConfiguration(int n) {
        switch (n) {
            case 0: {
                this.currentContent.speed = !this.currentContent.speed;
                break;
            }
            case 1: {
                this.currentContent.warning = !this.currentContent.warning;
                break;
            }
            case 2: {
                this.currentContent.acc = !this.currentContent.acc;
                break;
            }
            case 3: {
                this.currentContent.nightvision = !this.currentContent.nightvision;
                break;
            }
            case 4: {
                this.currentContent.roadsign = !this.currentContent.roadsign;
                break;
            }
            case 5: {
                this.currentContent.rgi = !this.currentContent.rgi;
                break;
            }
            case 6: {
                this.currentContent.navInfo = !this.currentContent.navInfo;
                break;
            }
            case 7: {
                this.currentContent.infoList = !this.currentContent.infoList;
                break;
            }
            case 8: {
                this.currentContent.hca = !this.currentContent.hca;
                break;
            }
            case 9: {
                this.currentContent.gra = !this.currentContent.gra;
                break;
            }
            case 10: {
                this.currentContent.telephone = !this.currentContent.telephone;
                break;
            }
        }
        this.dsiCarKombi.setHUDContent((HUDContent)this.currentContent);
    }

    private void setColorScheme(int n) {
        switch (n) {
            case 0: {
                this.dsiCarKombi.setHUDColour((int)this.colourDesign, (int)0);
                break;
            }
            case 1: {
                this.dsiCarKombi.setHUDColour((int)this.colourDesign, (int)1);
                break;
            }
        }
    }

    private void persistOffroadSetup(EventGeneric eventGeneric) throws GenericEventException {
        int n = eventGeneric.getInt((int)0);
        int n2 = eventGeneric.getInt((int)1);
        boolean bl = ServiceManager.configManagerDiag.isFeatureFlagSet((int)361) && !ServiceManager.configManagerDiag.isFeatureFlagSet((int)442);
        CarOffroad carOffroad = CarPersistenceServiceImpl.getInstance().loadCar().getCarOffroad();
        switch (n) {
            case 0: {
                ServiceManager.aslPropertyManager.valueChangedInteger((int)10555, (int)n2);
                if (bl) {
                    carOffroad.setOffroadLeftTubeNonNav((int)n2);
                } else {
                    carOffroad.setOffroadLeftTubeNav((int)n2);
                }
                carOffroad.setOffroadLeftTubeNav((int)n2);
                break;
            }
            case 1: {
                ServiceManager.aslPropertyManager.valueChangedInteger((int)10556, (int)n2);
                if (bl) {
                    carOffroad.setOffroadMiddleTubeNonNav((int)n2);
                    break;
                }
                carOffroad.setOffroadMiddleTubeNav((int)n2);
                break;
            }
            case 2: {
                ServiceManager.aslPropertyManager.valueChangedInteger((int)10557, (int)n2);
                if (bl) {
                    carOffroad.setOffroadRightTubeNonNav((int)n2);
                    break;
                }
                carOffroad.setOffroadRightTubeNav((int)n2);
                break;
            }
            default: {
                if (!this.isTraceEnabled()) break;
                this.trace((String)("BC.SET_OFFROAD_DISPLAY_PERSISTENCE: invalid parameter (" + n + ")"));
            }
        }
    }

    public void dsiCarKombiUpdateBCCurrentRange1(CarBCCurrentRange carBCCurrentRange, int n) {
        this.BCMENU1_COLLECTOR[4].itemUnit = this.bordComputerDistanceUnit((int)carBCCurrentRange.currentRangeUnit);
        this.BCMENU2_COLLECTOR[4].itemUnit = this.bordComputerDistanceUnit((int)carBCCurrentRange.currentRangeUnit);
        this.BCMENU3_COLLECTOR[4].itemUnit = this.bordComputerDistanceUnit((int)carBCCurrentRange.currentRangeUnit);
        this.BCMENU1_BI_COLLECTOR[4].itemUnit = this.bordComputerDistanceUnit((int)carBCCurrentRange.currentRangeUnit);
        this.BCMENU2_BI_COLLECTOR[4].itemUnit = this.bordComputerDistanceUnit((int)carBCCurrentRange.currentRangeUnit);
        this.BCMENU3_BI_COLLECTOR[4].itemUnit = this.bordComputerDistanceUnit((int)carBCCurrentRange.currentRangeUnit);
        this.BCMENU1_BI_COLLECTOR[7].itemUnit = this.bordComputerDistanceUnit((int)carBCCurrentRange.currentRangeUnit);
        this.BCMENU2_BI_COLLECTOR[7].itemUnit = this.bordComputerDistanceUnit((int)carBCCurrentRange.currentRangeUnit);
        this.BCMENU3_BI_COLLECTOR[7].itemUnit = this.bordComputerDistanceUnit((int)carBCCurrentRange.currentRangeUnit);
        this.primaryEngine = carBCCurrentRange;
        this.calcTotalRange();
        if (carBCCurrentRange.currentRangeValue < MAX_VALUE_INT_BC) {
            this.BCMENU1_COLLECTOR[4].value = carBCCurrentRange.currentRangeValue;
            this.BCMENU1_COLLECTOR[4].valueDecimal = 0;
            this.BCMENU2_COLLECTOR[4].value = carBCCurrentRange.currentRangeValue;
            this.BCMENU2_COLLECTOR[4].valueDecimal = 0;
            this.BCMENU3_COLLECTOR[4].value = carBCCurrentRange.currentRangeValue;
            this.BCMENU3_COLLECTOR[4].valueDecimal = 0;
            this.BCMENU1_BI_COLLECTOR[4].value = carBCCurrentRange.currentRangeValue;
            this.BCMENU1_BI_COLLECTOR[4].valueDecimal = 0;
            this.BCMENU2_BI_COLLECTOR[4].value = carBCCurrentRange.currentRangeValue;
            this.BCMENU2_BI_COLLECTOR[4].valueDecimal = 0;
            this.BCMENU3_BI_COLLECTOR[4].value = carBCCurrentRange.currentRangeValue;
            this.BCMENU3_BI_COLLECTOR[4].valueDecimal = 0;
        } else {
            this.BCMENU1_COLLECTOR[4].value = -1;
            this.BCMENU1_COLLECTOR[4].valueDecimal = 0;
            this.BCMENU2_COLLECTOR[4].value = -1;
            this.BCMENU2_COLLECTOR[4].valueDecimal = 0;
            this.BCMENU3_COLLECTOR[4].value = -1;
            this.BCMENU3_COLLECTOR[4].valueDecimal = 0;
            this.BCMENU1_BI_COLLECTOR[4].value = -1;
            this.BCMENU1_BI_COLLECTOR[4].valueDecimal = 0;
            this.BCMENU2_BI_COLLECTOR[4].value = -1;
            this.BCMENU2_BI_COLLECTOR[4].valueDecimal = 0;
            this.BCMENU3_BI_COLLECTOR[4].value = -1;
            this.BCMENU3_BI_COLLECTOR[4].valueDecimal = 0;
        }
        ListManager.getGenericASLList((int)10136).updateList((Object[])this.BCMENU1_COLLECTOR);
        ListManager.getGenericASLList((int)10137).updateList((Object[])this.BCMENU2_COLLECTOR);
        ListManager.getGenericASLList((int)10138).updateList((Object[])this.BCMENU3_COLLECTOR);
        ListManager.getGenericASLList((int)10139).updateList((Object[])this.BCMENU1_BI_COLLECTOR);
        ListManager.getGenericASLList((int)10140).updateList((Object[])this.BCMENU2_BI_COLLECTOR);
        ListManager.getGenericASLList((int)10141).updateList((Object[])this.BCMENU3_BI_COLLECTOR);
        this.BCMENU1_COLLECTOR_CLIENT = this.createClientApiBCList((CarBCMenuValueHolder[])this.BCMENU1_BI_COLLECTOR);
        this.BCMENU2_COLLECTOR_CLIENT = this.createClientApiBCList((CarBCMenuValueHolder[])this.BCMENU2_BI_COLLECTOR);
        this.BCMENU3_COLLECTOR_CLIENT = this.createClientApiBCList((CarBCMenuValueHolder[])this.BCMENU3_BI_COLLECTOR);
        this.getBordComputerServiceListener().updateBCMenu1((ArrayList)this.BCMENU1_COLLECTOR_CLIENT);
        this.getBordComputerServiceListener().updateBCMenu2((ArrayList)this.BCMENU2_COLLECTOR_CLIENT);
        this.getBordComputerServiceListener().updateBCMenu3((ArrayList)this.BCMENU3_COLLECTOR_CLIENT);
    }

    public void dsiCarKombiUpdateBCCurrentRange2(CarBCCurrentRange carBCCurrentRange, int n) {
        this.BCMENU1_BI_COLLECTOR[5].itemUnit = this.bordComputerDistanceUnit((int)carBCCurrentRange.currentRangeUnit);
        this.BCMENU2_BI_COLLECTOR[5].itemUnit = this.bordComputerDistanceUnit((int)carBCCurrentRange.currentRangeUnit);
        this.BCMENU3_BI_COLLECTOR[5].itemUnit = this.bordComputerDistanceUnit((int)carBCCurrentRange.currentRangeUnit);
        this.BCMENU1_BI_COLLECTOR[7].itemUnit = this.bordComputerDistanceUnit((int)carBCCurrentRange.currentRangeUnit);
        this.BCMENU2_BI_COLLECTOR[7].itemUnit = this.bordComputerDistanceUnit((int)carBCCurrentRange.currentRangeUnit);
        this.BCMENU3_BI_COLLECTOR[7].itemUnit = this.bordComputerDistanceUnit((int)carBCCurrentRange.currentRangeUnit);
        this.secondaryEngine = carBCCurrentRange;
        this.calcTotalRange();
        if (carBCCurrentRange.currentRangeValue < MAX_VALUE_INT_BC) {
            this.BCMENU1_BI_COLLECTOR[5].value = carBCCurrentRange.currentRangeValue;
            this.BCMENU1_BI_COLLECTOR[5].valueDecimal = 0;
            this.BCMENU2_BI_COLLECTOR[5].value = carBCCurrentRange.currentRangeValue;
            this.BCMENU2_BI_COLLECTOR[5].valueDecimal = 0;
            this.BCMENU3_BI_COLLECTOR[5].value = carBCCurrentRange.currentRangeValue;
            this.BCMENU3_BI_COLLECTOR[5].valueDecimal = 0;
            ASLCarBordComputerHsmTarget.writeIntegerToDatapool((int)10849, (int)carBCCurrentRange.currentRangeValue);
            ASLCarBordComputerHsmTarget.writeBooleanToDatapool((int)10850, (boolean)true);
        } else {
            this.BCMENU1_BI_COLLECTOR[5].value = -1;
            this.BCMENU1_BI_COLLECTOR[5].valueDecimal = 0;
            this.BCMENU2_BI_COLLECTOR[5].value = -1;
            this.BCMENU2_BI_COLLECTOR[5].valueDecimal = 0;
            this.BCMENU3_BI_COLLECTOR[5].value = -1;
            this.BCMENU3_BI_COLLECTOR[5].valueDecimal = 0;
            ASLCarBordComputerHsmTarget.writeIntegerToDatapool((int)10849, (int)-1);
            ASLCarBordComputerHsmTarget.writeBooleanToDatapool((int)10850, (boolean)false);
        }
        ListManager.getGenericASLList((int)10139).updateList((Object[])this.BCMENU1_BI_COLLECTOR);
        ListManager.getGenericASLList((int)10140).updateList((Object[])this.BCMENU2_BI_COLLECTOR);
        ListManager.getGenericASLList((int)10141).updateList((Object[])this.BCMENU3_BI_COLLECTOR);
        int n2 = 0;
        if (-1 != carBCCurrentRange.getCurrentRangeValue()) {
            if (this.currentDistanceUnit == 0) {
                n2 = carBCCurrentRange.getCurrentRangeValue();
            } else if (this.currentDistanceUnit == 1) {
                n2 = (int)((double)carBCCurrentRange.getCurrentRangeValue() / 0.621371);
            }
        }
        ASLCarBordComputerHsmTarget.writeIntegerToDatapool((int)10851, (int)n2);
    }

    private void calcTotalRange() {
        if (this.primaryEngine.getCurrentRangeValue() < MAX_VALUE_INT_BC && this.secondaryEngine.getCurrentRangeValue() < MAX_VALUE_INT_BC) {
            this.BCMENU1_BI_COLLECTOR[7].value = this.primaryEngine.getCurrentRangeValue() + this.secondaryEngine.getCurrentRangeValue();
            this.BCMENU1_BI_COLLECTOR[7].valueDecimal = 0;
            this.BCMENU2_BI_COLLECTOR[7].value = this.primaryEngine.getCurrentRangeValue() + this.secondaryEngine.getCurrentRangeValue();
            this.BCMENU2_BI_COLLECTOR[7].valueDecimal = 0;
            this.BCMENU3_BI_COLLECTOR[7].value = this.primaryEngine.getCurrentRangeValue() + this.secondaryEngine.getCurrentRangeValue();
            this.BCMENU3_BI_COLLECTOR[7].valueDecimal = 0;
        } else if (this.primaryEngine.getCurrentRangeValue() < MAX_VALUE_INT_BC) {
            this.BCMENU1_BI_COLLECTOR[7].value = this.primaryEngine.getCurrentRangeValue();
            this.BCMENU1_BI_COLLECTOR[7].valueDecimal = 0;
            this.BCMENU2_BI_COLLECTOR[7].value = this.primaryEngine.getCurrentRangeValue();
            this.BCMENU2_BI_COLLECTOR[7].valueDecimal = 0;
            this.BCMENU3_BI_COLLECTOR[7].value = this.primaryEngine.getCurrentRangeValue();
            this.BCMENU3_BI_COLLECTOR[7].valueDecimal = 0;
        } else if (this.secondaryEngine.getCurrentRangeValue() < MAX_VALUE_INT_BC) {
            this.BCMENU1_BI_COLLECTOR[7].value = this.secondaryEngine.getCurrentRangeValue();
            this.BCMENU1_BI_COLLECTOR[7].valueDecimal = 0;
            this.BCMENU2_BI_COLLECTOR[7].value = this.secondaryEngine.getCurrentRangeValue();
            this.BCMENU2_BI_COLLECTOR[7].valueDecimal = 0;
            this.BCMENU3_BI_COLLECTOR[7].value = this.secondaryEngine.getCurrentRangeValue();
            this.BCMENU3_BI_COLLECTOR[7].valueDecimal = 0;
        } else {
            this.BCMENU1_BI_COLLECTOR[7].value = -1;
            this.BCMENU1_BI_COLLECTOR[7].valueDecimal = 0;
            this.BCMENU2_BI_COLLECTOR[7].value = -1;
            this.BCMENU2_BI_COLLECTOR[7].valueDecimal = 0;
            this.BCMENU3_BI_COLLECTOR[7].value = -1;
            this.BCMENU3_BI_COLLECTOR[7].valueDecimal = 0;
        }
    }

    public void dsiCarKombiUpdateBCShortTermGeneral(BCShortTermGeneralData bCShortTermGeneralData, int n) {
        this.handleBCTermGeneral((CarBCDistance)bCShortTermGeneralData.getDistance(), (CarBCSpeed)bCShortTermGeneralData.getSpeed(), (CarBCTime)bCShortTermGeneralData.getTimeValue(), (CarBCMenuValueHolder[])this.BCMENU1_COLLECTOR, (GenericASLList)ListManager.getGenericASLList((int)10136), (boolean)false);
        this.handleBCTermGeneral((CarBCDistance)bCShortTermGeneralData.getDistance(), (CarBCSpeed)bCShortTermGeneralData.getSpeed(), (CarBCTime)bCShortTermGeneralData.getTimeValue(), (CarBCMenuValueHolder[])this.BCMENU1_BI_COLLECTOR, (GenericASLList)ListManager.getGenericASLList((int)10139), (boolean)true);
        this.BCMENU1_COLLECTOR_CLIENT = this.createClientApiBCList((CarBCMenuValueHolder[])this.BCMENU1_BI_COLLECTOR);
        this.getBordComputerServiceListener().updateBCMenu1((ArrayList)this.BCMENU1_COLLECTOR_CLIENT);
    }

    public void dsiCarKombiUpdateBCShortTermAverageConsumption1(CarBCConsumption carBCConsumption, int n) {
        this.handleNegativeValues((float)carBCConsumption.getConsumptionValue(), (int)10821);
        this.handleNegativeValues((float)carBCConsumption.getConsumptionValue(), (int)10824);
        this.handleCarBCConsumption((CarBCConsumption)carBCConsumption, (CarBCMenuValueHolder[])this.BCMENU1_COLLECTOR, (GenericASLList)ListManager.getGenericASLList((int)10136), (int)3, (int)10830);
        this.handleCarBCConsumption((CarBCConsumption)carBCConsumption, (CarBCMenuValueHolder[])this.BCMENU1_BI_COLLECTOR, (GenericASLList)ListManager.getGenericASLList((int)10139), (int)2, (int)10833);
        this.BCMENU1_COLLECTOR_CLIENT = this.createClientApiBCList((CarBCMenuValueHolder[])this.BCMENU1_BI_COLLECTOR);
        this.getBordComputerServiceListener().updateBCMenu1((ArrayList)this.BCMENU1_COLLECTOR_CLIENT);
    }

    public void dsiCarKombiUpdateBCShortTermAverageConsumption2(CarBCConsumption carBCConsumption, int n) {
        this.handleNegativeValues((float)carBCConsumption.getConsumptionValue(), (int)10827);
        this.handleCarBCConsumption((CarBCConsumption)carBCConsumption, (CarBCMenuValueHolder[])this.BCMENU1_BI_COLLECTOR, (GenericASLList)ListManager.getGenericASLList((int)10139), (int)3, (int)10836);
    }

    public void dsiCarKombiUpdateBCLongTermGeneral(BCLongTermGeneralData bCLongTermGeneralData, int n) {
        this.handleBCTermGeneral((CarBCDistance)bCLongTermGeneralData.getDistance(), (CarBCSpeed)bCLongTermGeneralData.getSpeed(), (CarBCTime)bCLongTermGeneralData.getTimeValue(), (CarBCMenuValueHolder[])this.BCMENU2_COLLECTOR, (GenericASLList)ListManager.getGenericASLList((int)10137), (boolean)false);
        this.handleBCTermGeneral((CarBCDistance)bCLongTermGeneralData.getDistance(), (CarBCSpeed)bCLongTermGeneralData.getSpeed(), (CarBCTime)bCLongTermGeneralData.getTimeValue(), (CarBCMenuValueHolder[])this.BCMENU2_BI_COLLECTOR, (GenericASLList)ListManager.getGenericASLList((int)10140), (boolean)true);
        this.BCMENU2_COLLECTOR_CLIENT = this.createClientApiBCList((CarBCMenuValueHolder[])this.BCMENU2_BI_COLLECTOR);
        this.getBordComputerServiceListener().updateBCMenu2((ArrayList)this.BCMENU2_COLLECTOR_CLIENT);
    }

    public void dsiCarKombiUpdateBCLongTermAverageConsumption1(CarBCConsumption carBCConsumption, int n) {
        this.handleNegativeValues((float)carBCConsumption.getConsumptionValue(), (int)10822);
        this.handleNegativeValues((float)carBCConsumption.getConsumptionValue(), (int)10825);
        this.handleCarBCConsumption((CarBCConsumption)carBCConsumption, (CarBCMenuValueHolder[])this.BCMENU2_COLLECTOR, (GenericASLList)ListManager.getGenericASLList((int)10137), (int)3, (int)10831);
        this.handleCarBCConsumption((CarBCConsumption)carBCConsumption, (CarBCMenuValueHolder[])this.BCMENU2_BI_COLLECTOR, (GenericASLList)ListManager.getGenericASLList((int)10140), (int)2, (int)10834);
        this.BCMENU2_COLLECTOR_CLIENT = this.createClientApiBCList((CarBCMenuValueHolder[])this.BCMENU2_BI_COLLECTOR);
        this.getBordComputerServiceListener().updateBCMenu2((ArrayList)this.BCMENU2_COLLECTOR_CLIENT);
    }

    public void dsiCarKombiUpdateBCLongTermAverageConsumption2(CarBCConsumption carBCConsumption, int n) {
        this.handleNegativeValues((float)carBCConsumption.getConsumptionValue(), (int)10828);
        this.handleCarBCConsumption((CarBCConsumption)carBCConsumption, (CarBCMenuValueHolder[])this.BCMENU2_BI_COLLECTOR, (GenericASLList)ListManager.getGenericASLList((int)10140), (int)3, (int)10837);
    }

    public void dsiCarKombiUpdateBCCycleAverageConsumption1(CarBCConsumption carBCConsumption, int n) {
        this.handleNegativeValues((float)carBCConsumption.getConsumptionValue(), (int)10823);
        this.handleNegativeValues((float)carBCConsumption.getConsumptionValue(), (int)10826);
        this.handleCarBCConsumption((CarBCConsumption)carBCConsumption, (CarBCMenuValueHolder[])this.BCMENU3_COLLECTOR, (GenericASLList)ListManager.getGenericASLList((int)10138), (int)3, (int)10832);
        this.handleCarBCConsumption((CarBCConsumption)carBCConsumption, (CarBCMenuValueHolder[])this.BCMENU3_BI_COLLECTOR, (GenericASLList)ListManager.getGenericASLList((int)10141), (int)2, (int)10835);
        this.BCMENU3_COLLECTOR_CLIENT = this.createClientApiBCList((CarBCMenuValueHolder[])this.BCMENU3_BI_COLLECTOR);
        this.getBordComputerServiceListener().updateBCMenu3((ArrayList)this.BCMENU3_COLLECTOR_CLIENT);
    }

    public void dsiCarKombiUpdateBCCycleAverageConsumption2(CarBCConsumption carBCConsumption, int n) {
        this.handleNegativeValues((float)carBCConsumption.getConsumptionValue(), (int)10829);
        this.handleCarBCConsumption((CarBCConsumption)carBCConsumption, (CarBCMenuValueHolder[])this.BCMENU3_BI_COLLECTOR, (GenericASLList)ListManager.getGenericASLList((int)10141), (int)3, (int)10838);
    }

    public void dsiCarKombiUpdateBCCycleGeneral(BCCycleGeneralData bCCycleGeneralData, int n) {
        this.data = bCCycleGeneralData;
        if (!this.startUp) {
            this.startUp = true;
            if (bCCycleGeneralData.getDistance().getDistanceUnit() == 0) {
                this.info().append((String)"distance.km=").append((double)bCCycleGeneralData.getDistance().getDistanceValue()).log();
            } else {
                this.info().append((String)"distance.mi=").append((double)bCCycleGeneralData.getDistance().getDistanceValue()).log();
            }
        }
        this.handleBCTermGeneral((CarBCDistance)bCCycleGeneralData.getDistance(), (CarBCSpeed)bCCycleGeneralData.getSpeed(), (CarBCTime)bCCycleGeneralData.getTimeValue(), (CarBCMenuValueHolder[])this.BCMENU3_COLLECTOR, (GenericASLList)ListManager.getGenericASLList((int)10138), (boolean)false);
        this.handleBCTermGeneral((CarBCDistance)bCCycleGeneralData.getDistance(), (CarBCSpeed)bCCycleGeneralData.getSpeed(), (CarBCTime)bCCycleGeneralData.getTimeValue(), (CarBCMenuValueHolder[])this.BCMENU3_BI_COLLECTOR, (GenericASLList)ListManager.getGenericASLList((int)10141), (boolean)true);
        this.BCMENU3_COLLECTOR_CLIENT = this.createClientApiBCList((CarBCMenuValueHolder[])this.BCMENU3_BI_COLLECTOR);
        this.getBordComputerServiceListener().updateBCMenu3((ArrayList)this.BCMENU3_COLLECTOR_CLIENT);
    }

    private void handleNegativeValues(float f, int n) {
        if (f >= 0.0f) {
            ASLCarBordComputerHsmTarget.writeBooleanToDatapool((int)n, (boolean)false);
        } else if ((double)f >= -0.9 || (double)f >= -0.1) {
            ASLCarBordComputerHsmTarget.writeBooleanToDatapool((int)n, (boolean)true);
        } else {
            ASLCarBordComputerHsmTarget.writeBooleanToDatapool((int)n, (boolean)false);
        }
    }

    private void handleBCTermGeneral(CarBCDistance carBCDistance, CarBCSpeed carBCSpeed, CarBCTime carBCTime, CarBCMenuValueHolder[] carBCMenuValueHolderArray, GenericASLList genericASLList, boolean bl) {
        this.handleBCTermGeneral((CarBCDistance)carBCDistance, (CarBCSpeed)carBCSpeed, (int)carBCTime.timeValue, (CarBCMenuValueHolder[])carBCMenuValueHolderArray, (GenericASLList)genericASLList, (boolean)bl);
    }

    private void handleBCTermGeneral(CarBCDistance carBCDistance, CarBCSpeed carBCSpeed, int n, CarBCMenuValueHolder[] carBCMenuValueHolderArray, GenericASLList genericASLList, boolean bl) {
        CarBCMenuValueHolder[] objectArray = carBCMenuValueHolderArray;
        objectArray[0].itemUnit = this.bordComputerDistanceUnit((int)carBCDistance.distanceUnit);
        int[] nArray = ASLCarUtil.double2IntArray((float)((float)carBCDistance.distanceValue), (int)1);
        objectArray[0].value = nArray[0];
        objectArray[0].valueDecimal = nArray[1];
        objectArray[1].value = n;
        objectArray[1].valueDecimal = -1;
        objectArray[1].itemUnit = 2;
        float f = carBCSpeed.speedValue;
        if ((double)f < MAX_VALUE_DOUBLE_BC) {
            if (bl) {
                objectArray[6].itemUnit = this.bordComputerSpeedUnit((int)carBCSpeed.speedUnit);
                nArray = ASLCarUtil.double2IntArray((float)f, (int)1);
                ((CarBCMenuValueHolder)objectArray[6]).value = nArray[0];
                ((CarBCMenuValueHolder)objectArray[6]).valueDecimal = nArray[1];
            } else {
                objectArray[2].itemUnit = this.bordComputerSpeedUnit((int)carBCSpeed.speedUnit);
                nArray = ASLCarUtil.double2IntArray((float)f, (int)1);
                ((CarBCMenuValueHolder)objectArray[2]).value = nArray[0];
                ((CarBCMenuValueHolder)objectArray[2]).valueDecimal = nArray[1];
            }
        } else if (bl) {
            objectArray[6].value = -1;
            objectArray[6].valueDecimal = 0;
        } else {
            objectArray[2].value = -1;
            objectArray[2].valueDecimal = 0;
        }
        genericASLList.updateList((Object[])objectArray);
    }

    private void handleCarBCConsumption(CarBCConsumption carBCConsumption, CarBCMenuValueHolder[] carBCMenuValueHolderArray, GenericASLList genericASLList, int n, int n2) {
        CarBCMenuValueHolder[] objectArray = carBCMenuValueHolderArray;
        objectArray[n].itemUnit = this.bordComputerConsumptionUnit((int)carBCConsumption.getConsumptionUnit());
        float f = this.getConsumptionMappingValueFor((float)carBCConsumption.getConsumptionValue());
        if ((double)f < MAX_VALUE_DOUBLE_BC) {
            ASLCarBordComputerHsmTarget.writeBooleanToDatapool((int)n2, (boolean)true);
            int[] nArray = ASLCarUtil.double2IntArray((float)f, (int)1);
            objectArray[n].value = nArray[0];
            ((CarBCMenuValueHolder)objectArray[n]).valueDecimal = nArray[1];
            if (this.isTraceEnabled()) {
                this.trace().append((String)"Consumption Values: ").append((int)nArray[0]).append((String)".").append((int)nArray[1]).log();
            }
        } else {
            ASLCarBordComputerHsmTarget.writeBooleanToDatapool((int)n2, (boolean)false);
            objectArray[n].value = -1;
            objectArray[n].valueDecimal = 0;
        }
        genericASLList.updateList((Object[])objectArray);
    }

    private float getConsumptionMappingValueFor(float f) {
        if ((double)f == -3276.8 || (double)f == -3276.7 || (double)f == -3276.6 || (double)f == -3276.5) {
            return (float)MAX_VALUE_DOUBLE_BC;
        }
        return f;
    }

    public void dsiCarKombiUpdateBCMenue1Config(BCMenueConfiguration bCMenueConfiguration, int n) {
        this.swfixForceSpeedWarning(bCMenueConfiguration, n, DSICarKombi.BCMENUE_ONE);
        this.handleBCMenueConfig((BCMenueConfiguration)bCMenueConfiguration);
    }

    public void dsiCarKombiUpdateBCMenue2Config(BCMenueConfiguration bCMenueConfiguration, int n) {
        this.swfixForceSpeedWarning(bCMenueConfiguration, n, DSICarKombi.BCMENUE_TWO);
        this.handleBCMenueConfig((BCMenueConfiguration)bCMenueConfiguration);
    }

    public void dsiCarKombiUpdateBCMenue3Config(BCMenueConfiguration bCMenueConfiguration, int n) {
        this.swfixForceSpeedWarning(bCMenueConfiguration, n, DSICarKombi.BCMENUE_THREE);
        this.handleBCMenueConfig((BCMenueConfiguration)bCMenueConfiguration);
    }

    public void dsiCarKombiUpdateBCOilTemperature(boolean bl, int n) {
        this.toggleDisplayConfiguration[10] = Boolean.valueOf((boolean)bl);
        this.informHmiMFA();
    }

    public void dsiCarKombiUpdateBCAstaMFA(boolean bl, int n) {
        this.toggleDisplayConfiguration[11] = Boolean.valueOf((boolean)bl);
        this.informHmiMFA();
    }

    public void dsiCarKombiUpdateBCDigitalSpeed(boolean bl, int n) {
        this.toggleDisplayConfiguration[8] = Boolean.valueOf((boolean)bl);
        this.informHmiMFA();
    }

    public void dsiCarKombiUpdateBCConsumerDisplay(boolean bl, int n) {
        this.toggleDisplayConfiguration[3] = Boolean.valueOf((boolean)bl);
        this.informHmiMFA();
    }

    public void dsiCarKombiUpdateBCLifeTipsDisplay(boolean bl, int n) {
        this.toggleDisplayConfiguration[4] = Boolean.valueOf((boolean)bl);
        this.informHmiMFA();
    }

    public void dsiCarKombiUpdateBCVzaMFA(boolean bl, int n) {
        this.toggleDisplayConfiguration[13] = Boolean.valueOf((boolean)bl);
        this.informHmiMFA();
    }

    /* The cluster can restore a disabled flag after waking or switching driver profiles.
     * A confirmation or a quiet period starts a new series of attempts for that menu. */
    private static final int SWFIX_MAX_ATTEMPTS = 3;
    private static final long SWFIX_MIN_INTERVAL_MS = 5000L;
    private static final long SWFIX_QUIET_INTERVAL_MS = 30000L;
    private final int[] swfixAttempts = new int[DSICarKombi.BCMENUE_MAX_VALUES];
    private final long[] swfixLastAttempt = new long[DSICarKombi.BCMENUE_MAX_VALUES];
    private final long[] swfixLastDisabledUpdate = new long[DSICarKombi.BCMENUE_MAX_VALUES];

    private void swfixForceSpeedWarning(BCMenueConfiguration cfg, int validity, int menu) {
        try {
            if (cfg == null || validity != 1) {
                return;
            }
            if (cfg.speedWarningFIS) {
                if (this.swfixAttempts[menu] > 0) {
                    this.swfixAttempts[menu] = 0;
                    hmi.patches.log.PatchLogger.SPEED_WARNING.info("Menu " + menu + ": cluster confirmed speedWarningFIS=true");
                }
                return;
            }
            if (this.dsiCarKombi == null) {
                return;
            }
            long now = System.currentTimeMillis();
            long previousUpdate = this.swfixLastDisabledUpdate[menu];
            this.swfixLastDisabledUpdate[menu] = now;
            if (now < previousUpdate || now - previousUpdate >= SWFIX_QUIET_INTERVAL_MS) {
                this.swfixAttempts[menu] = 0;
            }
            int attempts = this.swfixAttempts[menu];
            if (attempts > 0 && now - this.swfixLastAttempt[menu] < SWFIX_MIN_INTERVAL_MS) {
                return;
            }
            if (attempts >= SWFIX_MAX_ATTEMPTS) {
                if (attempts == SWFIX_MAX_ATTEMPTS) {
                    this.swfixAttempts[menu]++;
                    hmi.patches.log.PatchLogger.SPEED_WARNING.warn("Menu " + menu + ": cluster still reports speedWarningFIS=false after " + attempts + " requests");
                }
                return;
            }
            BCMenueConfiguration out = new BCMenueConfiguration();
            out.cruisingRange = cfg.cruisingRange;
            out.averageConsumption = cfg.averageConsumption;
            out.currentConsumption = cfg.currentConsumption;
            out.averageSpeed = cfg.averageSpeed;
            out.drivingTime = cfg.drivingTime;
            out.drivenDistance = cfg.drivenDistance;
            out.menueDisplay = cfg.menueDisplay;
            out.refuelVolume = cfg.refuelVolume;
            out.speedWarningFIS = true;
            out.coolantTemp = cfg.coolantTemp;
            out.secondarySpeed = cfg.secondarySpeed;
            out.resetTime = cfg.resetTime;
            out.comfortPowerConsumption = cfg.comfortPowerConsumption;
            out.zeroEmissionTime = cfg.zeroEmissionTime;
            out.zeroEmissionDistance = cfg.zeroEmissionDistance;
            this.swfixAttempts[menu]++;
            this.swfixLastAttempt[menu] = now;
            hmi.patches.log.PatchLogger.SPEED_WARNING.info("Menu " + menu + ": enabling speedWarningFIS, attempt " + this.swfixAttempts[menu]);
            this.dsiCarKombi.setBCMenueConfig(out, menu);
        } catch (Throwable t) {
            hmi.patches.log.PatchLogger.SPEED_WARNING.error("ERROR: " + t);
        }
    }

    private void handleBCMenueConfig(BCMenueConfiguration bCMenueConfiguration) {
        this.bcConfiguration = bCMenueConfiguration;
        this.toggleDisplayConfiguration[0] = Boolean.valueOf((boolean)bCMenueConfiguration.currentConsumption);
        this.toggleDisplayConfiguration[5] = Boolean.valueOf((boolean)bCMenueConfiguration.drivingTime);
        this.toggleDisplayConfiguration[6] = Boolean.valueOf((boolean)bCMenueConfiguration.drivenDistance);
        this.toggleDisplayConfiguration[7] = Boolean.valueOf((boolean)bCMenueConfiguration.averageSpeed);
        this.toggleDisplayConfiguration[1] = Boolean.valueOf((boolean)bCMenueConfiguration.averageConsumption);
        this.toggleDisplayConfiguration[9] = Boolean.valueOf((boolean)bCMenueConfiguration.speedWarningFIS);
        this.toggleDisplayConfiguration[12] = Boolean.valueOf((boolean)bCMenueConfiguration.coolantTemp);
        this.toggleDisplayConfiguration[2] = Boolean.valueOf((boolean)bCMenueConfiguration.refuelVolume);
        this.informHmiMFA();
    }

    public void dsiCarKombiUpdateHUDBrightness(byte by, int n) {
        this.HUD_BRIGTHNESS_VALUE = (int)by;
        ASLCarBordComputerHsmTarget.writeIntegerToDatapool((int)10522, (int)this.HUD_BRIGTHNESS_VALUE);
    }

    public void dsiCarKombiUpdateHUDContent(HUDContent hUDContent, int n) {
        this.currentContent = hUDContent;
        this.hudContent[0] = Boolean.valueOf((boolean)hUDContent.isSpeed());
        this.hudContent[1] = Boolean.valueOf((boolean)hUDContent.isWarning());
        this.hudContent[2] = Boolean.valueOf((boolean)hUDContent.isAcc());
        this.hudContent[3] = Boolean.valueOf((boolean)hUDContent.isNightvision());
        this.hudContent[4] = Boolean.valueOf((boolean)hUDContent.isRoadsign());
        this.hudContent[5] = Boolean.valueOf((boolean)hUDContent.isRgi());
        this.hudContent[6] = Boolean.valueOf((boolean)hUDContent.isNavInfo());
        this.hudContent[7] = Boolean.valueOf((boolean)hUDContent.isInfoList());
        this.hudContent[8] = Boolean.valueOf((boolean)hUDContent.isHca());
        this.hudContent[9] = Boolean.valueOf((boolean)hUDContent.isGra());
        this.hudContent[10] = Boolean.valueOf((boolean)hUDContent.isTelephone());
        ListManager.getGenericASLList((int)10128).updateList((Object[])this.hudContent);
    }

    public void dsiCarKombiUpdateHUDColour(int n, int n2, int n3) {
        n = this.colourDesign;
        switch (n2) {
            case 1: {
                ServiceManager.aslPropertyManager.valueChangedInteger((int)10521, (int)1);
                break;
            }
            case 0: {
                ServiceManager.aslPropertyManager.valueChangedInteger((int)10521, (int)0);
                break;
            }
        }
    }

    public void dsiCarKombiUpdateBCTankLevel1(BCTankLevel bCTankLevel, int n) {
        this.tankLevel1 = bCTankLevel.tankLevelValue;
        this.setCombinedTanklevel();
    }

    private void setCombinedTanklevel() {
        ServiceManager.aslPropertyManager.valueChangedInteger((int)10607, (int)(this.secondaryEngineType != 0 ? Math.round((float)((float)(this.tankLevel1 + this.tankLevel2))) / 2 : Math.round((float)((float)(this.tankLevel1 + this.tankLevel1))) / 2));
    }

    public void dsiCarKombiUpdateBCTankLevel2(BCTankLevel bCTankLevel, int n) {
        this.tankLevel2 = bCTankLevel.tankLevelValue;
        this.setCombinedTanklevel();
    }

    public void dsiCarEcoUpdateBCmEConsumption(int n, int n2, int n3, int n4) {
        if (n <= n2) {
            boolean bl = false;
            if (this.currentMaxConsuptionValue != n2) {
                this.lowerBound = 0;
                this.upperBound = 0;
                this.currentConsumptionQuanto = (int)((double)n2 * 0.05);
                this.currentMaxConsuptionValue = n2;
            }
            while (n > this.upperBound) {
                bl = true;
                this.upperBound += this.currentConsumptionQuanto;
                this.lowerBound = this.upperBound - this.currentConsumptionQuanto;
            }
            while (n < this.lowerBound) {
                bl = true;
                this.lowerBound -= this.currentConsumptionQuanto;
                this.upperBound = this.lowerBound + this.currentConsumptionQuanto;
            }
            if (bl || n3 != this.currentConsumptionUnit || n == 0 || this.oldConsumptionValue == 0 && n > this.oldConsumptionValue) {
                this.oldConsumptionValue = n;
                this.informModelConsumptionValues((int)n, (int)n2, (int)n3);
            }
        } else if (this.isTraceEnabled()) {
            this.trace().append((String)"ERROR ECO: max-value is smaller than consumption value!").log();
        }
    }

    private void informModelConsumptionValues(int n, int n2, int n3) {
        this.consumptionValues.car_bordcomputer_eco_comfort_consumption_value = n;
        if (n2 != this.currentConsumptionMaxValue) {
            this.currentConsumptionMaxValue = n2;
            this.consumptionValues.car_bordcomputer_eco_comfort_consumption_max = n2;
        }
        if (n3 != this.currentConsumptionUnit) {
            this.currentConsumptionUnit = n3;
            switch (n3) {
                case 2: {
                    this.consumptionValues.car_bordcomputer_eco_comfort_consumption_unit = 0;
                    break;
                }
                case 5: {
                    this.consumptionValues.car_bordcomputer_eco_comfort_consumption_unit = 1;
                    break;
                }
                case 11: {
                    this.consumptionValues.car_bordcomputer_eco_comfort_consumption_unit = 2;
                    break;
                }
                case 8: {
                    this.consumptionValues.car_bordcomputer_eco_comfort_consumption_unit = 3;
                    break;
                }
                case 22: {
                    this.consumptionValues.car_bordcomputer_eco_comfort_consumption_unit = 4;
                    break;
                }
                case 14: {
                    this.consumptionValues.car_bordcomputer_eco_comfort_consumption_unit = 5;
                    break;
                }
                case 17: {
                    this.consumptionValues.car_bordcomputer_eco_comfort_consumption_unit = 6;
                    break;
                }
            }
        }
        ListManager.getGenericASLList((int)10142).updateList((Object[])this.consumptionValueHMI);
    }

    public void dsiCarEcoUpdateBCmEViewOptions(BCmEViewOptions bCmEViewOptions, int n) {
        if (bCmEViewOptions.getConsumerListConsumption().getState() == 0) {
            this.registerOnEco();
            this.dsiCarEco.clearNotification((int[])new int[]{34, 40}, (DSIListener)this.dsiEcoListener);
            this.getConsumerListConsumptionController().setListAvailable((boolean)false);
        } else {
            this.registerOnEcoConsumersListConsumption();
            this.dsiCarEco.clearNotification((int[])new int[]{2, 39}, (DSIListener)this.dsiEcoListener);
            this.getConsumerListConsumptionController().setListAvailable((boolean)true);
        }
        if (2 == bCmEViewOptions.getCurrentRange().getState()) {
            ASLCarBordComputerHsmTarget.writeBooleanToDatapool((int)10847, (boolean)true);
        } else {
            ASLCarBordComputerHsmTarget.writeBooleanToDatapool((int)10847, (boolean)false);
        }
    }

    public void dsiCarEcoUpdateBCmEListUpdateInfo(BCmEListUpdateInfo bCmEListUpdateInfo, int n) {
        this.dsiProxy.clearWaitingRequests((Class)(class$org$dsi$ifc$careco$DSICarEco == null ? (class$org$dsi$ifc$careco$DSICarEco = ASLCarBordComputerHsmTarget.class$((String)"org.dsi.ifc.careco.DSICarEco")) : class$org$dsi$ifc$careco$DSICarEco), (String)"requestBCmEConsumerList");
        this.getConsumerListController().getConsumerListDsiListener().updateBCmEListUpdateInfo((BCmEListUpdateInfo)bCmEListUpdateInfo, (int)n);
    }

    public void dsiCarEcoUpdateBCmEConsumerListTotalNumberOfElements(int n, int n2) {
        this.getConsumerListController().getConsumerListDsiListener().updateBCmEConsumerListTotalNumberOfElements((int)n, (int)n2);
    }

    public void dsiCarEcoResponseBCmEConsumerList(BCmEListUpdateInfo bCmEListUpdateInfo, BCmEConsumerList[] bCmEConsumerListArray) {
        this.getConsumerListController().getConsumerListDsiListener().responseBCmEConsumerList((BCmEListUpdateInfo)bCmEListUpdateInfo, (BCmEConsumerList[])bCmEConsumerListArray);
    }

    public void dsiCarEcoUpdateBCmEConsumerListConsumptionUpdateInfo(BCmEListUpdateInfo bCmEListUpdateInfo, int n) {
        this.dsiProxy.clearWaitingRequests((Class)(class$org$dsi$ifc$careco$DSICarEco == null ? (class$org$dsi$ifc$careco$DSICarEco = ASLCarBordComputerHsmTarget.class$((String)"org.dsi.ifc.careco.DSICarEco")) : class$org$dsi$ifc$careco$DSICarEco), (String)"requestBCmEConsumerListConsumption");
        this.getConsumerListConsumptionController().getConsumerListDsiListener().updateBCmEConsumerListConsumptionUpdateInfo((BCmEListUpdateInfo)bCmEListUpdateInfo, (int)n);
    }

    public void dsiCarEcoUpdateBCmEConsumerListConsumptionTotalNumberOfElements(int n, int n2) {
        this.getConsumerListConsumptionController().getConsumerListDsiListener().updateBCmEConsumerListConsumptionTotalNumberOfElements((int)n, (int)n2);
    }

    public void dsiCarEcoResponseBCmEConsumerListConsumptionRA0(BCmEListUpdateInfo bCmEListUpdateInfo, BCmEConsumerListConsumptionRA0[] bCmEConsumerListConsumptionRA0Array) {
        this.getConsumerListConsumptionController().getConsumerListDsiListener().responseBCmEConsumerListConsumptionRA0((BCmEListUpdateInfo)bCmEListUpdateInfo, (BCmEConsumerListConsumptionRA0[])bCmEConsumerListConsumptionRA0Array);
    }

    public void dsiCarEcoResponseBCmEConsumerListConsumptionRA1(BCmEListUpdateInfo bCmEListUpdateInfo, BCmEConsumerListConsumptionRA1[] bCmEConsumerListConsumptionRA1Array) {
        this.getConsumerListConsumptionController().getConsumerListDsiListener().responseBCmEConsumerListConsumptionRA1((BCmEListUpdateInfo)bCmEListUpdateInfo, (BCmEConsumerListConsumptionRA1[])bCmEConsumerListConsumptionRA1Array);
    }

    public void dsiCarEcoResponseBCmEConsumerListConsumptionRAF(BCmEListUpdateInfo bCmEListUpdateInfo, int[] nArray) {
        this.getConsumerListConsumptionController().getConsumerListDsiListener().responseBCmEConsumerListConsumptionRAF((BCmEListUpdateInfo)bCmEListUpdateInfo, (int[])nArray);
    }

    private void informHmiMFA() {
        this.CURRENTDISPLAYCONFIGURATION = this.toggleDisplayConfiguration;
        ListManager.getGenericASLList((int)10129).updateList((Object[])this.toggleDisplayConfiguration);
    }

    protected int bordComputerDistanceUnit(int n) {
        switch (n) {
            case 0: {
                return 0;
            }
            case 1: {
                return 1;
            }
        }
        this.error((String)"Bord Computer: Unit does not match with the model");
        return 0;
    }

    protected int bordComputerSpeedUnit(int n) {
        switch (n) {
            case 0: {
                return 3;
            }
            case 1: {
                return 4;
            }
        }
        this.error((String)"Bord Computer: Unit does not match with the model");
        return 0;
    }

    protected int bordComputerConsumptionUnit(int n) {
        switch (n) {
            case 3: {
                return 8;
            }
            case 4: {
                return 7;
            }
            case 0: {
                return 5;
            }
            case 1: {
                return 6;
            }
            case 2: {
                return 9;
            }
            case 10: {
                return 14;
            }
            case 6: {
                return 11;
            }
            case 7: {
                return 12;
            }
            case 9: {
                return 13;
            }
            case 5: {
                return 15;
            }
            case 8: {
                return 16;
            }
            case 11: {
                return 17;
            }
            case 12: {
                return 18;
            }
            case 14: {
                return 19;
            }
            case 15: {
                return 20;
            }
            case 17: {
                return 21;
            }
            case 18: {
                return 22;
            }
            case 19: {
                return 23;
            }
            case 20: {
                return 24;
            }
            case 21: {
                return 25;
            }
            case 22: {
                return 26;
            }
            case 23: {
                return 27;
            }
            case 24: {
                return 28;
            }
            case 25: {
                return 29;
            }
        }
        this.error((String)"Bord Computer: Consumption unit does not match with the model");
        return 5;
    }

    private void initPrivateDPPropertyValues() {
        this.initPrivateDPProperty_DisplayConfigurationList();
        this.initPrivateDPProperty_HUD();
        this.initPrivateDPProperty_BCMenu1();
        this.initPrivateDPProperty_BCMenu2();
        this.initPrivateDPProperty_BCMenu3();
        this.initPrivateDPProerty_BCMenu1_BiValent();
        this.initPrivateDPProerty_BCMenu2_BiValent();
        this.initPrivateDPProerty_BCMenu3_BiValent();
        this.HUD_BRIGTHNESS_VALUE = 50;
    }

    private void initPrivateDPProperty_DisplayConfigurationList() {
        this.toggleDisplayConfiguration[0] = Boolean.valueOf((boolean)false);
        this.toggleDisplayConfiguration[5] = Boolean.valueOf((boolean)false);
        this.toggleDisplayConfiguration[6] = Boolean.valueOf((boolean)false);
        this.toggleDisplayConfiguration[7] = Boolean.valueOf((boolean)false);
        this.toggleDisplayConfiguration[1] = Boolean.valueOf((boolean)false);
        this.toggleDisplayConfiguration[3] = Boolean.valueOf((boolean)false);
        this.toggleDisplayConfiguration[4] = Boolean.valueOf((boolean)false);
        this.toggleDisplayConfiguration[8] = Boolean.valueOf((boolean)false);
        this.toggleDisplayConfiguration[10] = Boolean.valueOf((boolean)false);
        this.toggleDisplayConfiguration[9] = Boolean.valueOf((boolean)false);
        this.toggleDisplayConfiguration[11] = Boolean.valueOf((boolean)false);
        this.toggleDisplayConfiguration[12] = Boolean.valueOf((boolean)false);
        this.toggleDisplayConfiguration[2] = Boolean.valueOf((boolean)false);
        this.toggleDisplayConfiguration[13] = Boolean.valueOf((boolean)false);
        ListManager.getGenericASLList((int)10129).updateList((Object[])this.toggleDisplayConfiguration);
        this.CURRENTDISPLAYCONFIGURATION = this.toggleDisplayConfiguration;
    }

    private void initPrivateDPProperty_BCMenu1() {
        CarBCMenuValueHolder[] objectArray = new CarBCMenuValueHolder[]{new CarBCMenuValueHolder((int)-1, (int)0, (int)10), new CarBCMenuValueHolder((int)-1, (int)0, (int)10), new CarBCMenuValueHolder((int)-1, (int)0, (int)10), new CarBCMenuValueHolder((int)-1, (int)0, (int)10), new CarBCMenuValueHolder((int)-1, (int)0, (int)10)};
        this.BCMENU1_COLLECTOR = objectArray;
        ListManager.getGenericASLList((int)10136).updateList((Object[])objectArray);
        ASLCarBordComputerHsmTarget.writeBooleanToDatapool((int)10830, (boolean)false);
    }

    private void initPrivateDPProperty_BCMenu2() {
        CarBCMenuValueHolder[] objectArray = new CarBCMenuValueHolder[]{new CarBCMenuValueHolder((int)-1, (int)0, (int)10), new CarBCMenuValueHolder((int)-1, (int)0, (int)10), new CarBCMenuValueHolder((int)-1, (int)0, (int)10), new CarBCMenuValueHolder((int)-1, (int)0, (int)10), new CarBCMenuValueHolder((int)-1, (int)0, (int)10)};
        this.BCMENU2_COLLECTOR = objectArray;
        ListManager.getGenericASLList((int)10137).updateList((Object[])objectArray);
        ASLCarBordComputerHsmTarget.writeBooleanToDatapool((int)10831, (boolean)false);
    }

    private void initPrivateDPProperty_BCMenu3() {
        CarBCMenuValueHolder[] objectArray = new CarBCMenuValueHolder[]{new CarBCMenuValueHolder((int)-1, (int)0, (int)10), new CarBCMenuValueHolder((int)-1, (int)0, (int)10), new CarBCMenuValueHolder((int)-1, (int)0, (int)10), new CarBCMenuValueHolder((int)-1, (int)0, (int)10), new CarBCMenuValueHolder((int)-1, (int)0, (int)10)};
        this.BCMENU3_COLLECTOR = objectArray;
        ListManager.getGenericASLList((int)10138).updateList((Object[])objectArray);
        ASLCarBordComputerHsmTarget.writeBooleanToDatapool((int)10832, (boolean)false);
    }

    private void initPrivateDPProerty_BCMenu1_BiValent() {
        CarBCMenuValueHolder[] objectArray = new CarBCMenuValueHolder[]{new CarBCMenuValueHolder((int)-1, (int)0, (int)10), new CarBCMenuValueHolder((int)-1, (int)0, (int)10), new CarBCMenuValueHolder((int)-1, (int)0, (int)10), new CarBCMenuValueHolder((int)-1, (int)0, (int)10), new CarBCMenuValueHolder((int)-1, (int)0, (int)10), new CarBCMenuValueHolder((int)-1, (int)0, (int)10), new CarBCMenuValueHolder((int)-1, (int)0, (int)10), new CarBCMenuValueHolder((int)-1, (int)0, (int)10)};
        this.BCMENU1_BI_COLLECTOR = objectArray;
        ListManager.getGenericASLList((int)10139).updateList((Object[])objectArray);
        ASLCarBordComputerHsmTarget.writeBooleanToDatapool((int)10833, (boolean)false);
    }

    private void initPrivateDPProerty_BCMenu2_BiValent() {
        CarBCMenuValueHolder[] objectArray = new CarBCMenuValueHolder[]{new CarBCMenuValueHolder((int)-1, (int)0, (int)10), new CarBCMenuValueHolder((int)-1, (int)0, (int)10), new CarBCMenuValueHolder((int)-1, (int)0, (int)10), new CarBCMenuValueHolder((int)-1, (int)0, (int)10), new CarBCMenuValueHolder((int)-1, (int)0, (int)10), new CarBCMenuValueHolder((int)-1, (int)0, (int)10), new CarBCMenuValueHolder((int)-1, (int)0, (int)10), new CarBCMenuValueHolder((int)-1, (int)0, (int)10)};
        this.BCMENU2_BI_COLLECTOR = objectArray;
        ListManager.getGenericASLList((int)10140).updateList((Object[])objectArray);
        ASLCarBordComputerHsmTarget.writeBooleanToDatapool((int)10834, (boolean)false);
    }

    private void initPrivateDPProerty_BCMenu3_BiValent() {
        CarBCMenuValueHolder[] objectArray = new CarBCMenuValueHolder[]{new CarBCMenuValueHolder((int)-1, (int)0, (int)10), new CarBCMenuValueHolder((int)-1, (int)0, (int)10), new CarBCMenuValueHolder((int)-1, (int)0, (int)10), new CarBCMenuValueHolder((int)-1, (int)0, (int)10), new CarBCMenuValueHolder((int)-1, (int)0, (int)10), new CarBCMenuValueHolder((int)-1, (int)0, (int)10), new CarBCMenuValueHolder((int)-1, (int)0, (int)10), new CarBCMenuValueHolder((int)-1, (int)0, (int)10)};
        this.BCMENU3_BI_COLLECTOR = objectArray;
        ListManager.getGenericASLList((int)10141).updateList((Object[])objectArray);
        ASLCarBordComputerHsmTarget.writeBooleanToDatapool((int)10835, (boolean)false);
    }

    private void initPrivateDPProperty_HUD() {
        this.hudContent[0] = Boolean.valueOf((boolean)false);
        this.hudContent[1] = Boolean.valueOf((boolean)false);
        this.hudContent[2] = Boolean.valueOf((boolean)false);
        this.hudContent[3] = Boolean.valueOf((boolean)false);
        this.hudContent[4] = Boolean.valueOf((boolean)false);
        this.hudContent[5] = Boolean.valueOf((boolean)false);
        this.hudContent[6] = Boolean.valueOf((boolean)false);
        this.hudContent[7] = Boolean.valueOf((boolean)false);
        this.hudContent[8] = Boolean.valueOf((boolean)false);
        this.hudContent[9] = Boolean.valueOf((boolean)false);
        this.hudContent[10] = Boolean.valueOf((boolean)false);
        ListManager.getGenericASLList((int)10128).updateList((Object[])this.hudContent);
    }

    public void dsiCarKombiUpdateCompassInfo(int n, int n2, int n3) {
        CarCompassInfoCollector carCompassInfoCollector = new CarCompassInfoCollector();
        carCompassInfoCollector.car_compass_info_angle = n2;
        carCompassInfoCollector.car_compass_info_direction = n;
        ListManager.getGenericASLList((int)10127).updateListItem((int)0, (Object)carCompassInfoCollector);
    }

    public void dsiCarVehicleStatesUpdateDynamicVehicleInfoHighFrequentViewOptions(DynamicVehicleInfoHighFrequentViewOptions dynamicVehicleInfoHighFrequentViewOptions, int n) {
        if (dynamicVehicleInfoHighFrequentViewOptions.getWheelAngle().getState() == 2) {
            if (!this.dynamicVehicleInfoHighFrequentNotificationSet) {
                this.dsiCarVehicleState.setNotification((int[])new int[]{14}, (DSIListener)this.dsiCarVehicleStateListener);
                this.dynamicVehicleInfoHighFrequentNotificationSet = true;
            }
        } else if (this.dynamicVehicleInfoHighFrequentNotificationSet) {
            this.dsiCarVehicleState.clearNotification((int[])new int[]{14}, (DSIListener)this.dsiCarVehicleStateListener);
            this.dynamicVehicleInfoHighFrequentNotificationSet = false;
        }
    }

    public void dsiCarVehicleStatesUpdateDynamicVehicleInfoHighFrequent(DynamicVehicleInfoHighFrequent dynamicVehicleInfoHighFrequent, int n) {
        if (this.currentDsiWheelAngle != dynamicVehicleInfoHighFrequent.wheelAngle) {
            this.currentDsiWheelAngle = dynamicVehicleInfoHighFrequent.wheelAngle;
            int n2 = this.currentDsiWheelAngle / 15;
            if (n2 != this.currentSteeringWheelAngle) {
                if (this.isTraceEnabled()) {
                    this.trace().append((String)"BC.vehicleInfoHighFrequent.wheelAngle: ").append((int)dynamicVehicleInfoHighFrequent.getWheelAngle()).append((String)", valid").append((int)n).log();
                }
                this.currentSteeringWheelAngle = n2;
                ASLCarBordComputerHsmTarget.writeIntegerToDatapool((int)10444, (int)n2);
            }
        }
    }

    public void dsiCarKombiUpdateBCOilTemperatureValue(CarBCTemperature carBCTemperature, int n) {
        int n2;
        if (this.isTraceEnabled()) {
            this.trace().append((String)"BC.oilTemp: ").append((float)carBCTemperature.temperatureValue).append((String)", unit").append((int)carBCTemperature.temperatureUnit).log();
        }
        if ((n2 = carBCTemperature.getTemperatureUnit()) == 0) {
            ASLCarBordComputerHsmTarget.writeIntegerToDatapool((int)10564, (int)50);
            ASLCarBordComputerHsmTarget.writeIntegerToDatapool((int)10565, (int)150);
        } else {
            ASLCarBordComputerHsmTarget.writeIntegerToDatapool((int)10566, (int)120);
            ASLCarBordComputerHsmTarget.writeIntegerToDatapool((int)10567, (int)310);
        }
        ASLCarBordComputerHsmTarget.writeIntegerToDatapool((int)10536, (int)(n2 == 0 ? 0 : 1));
        if (carBCTemperature.getState() != 1) {
            ASLCarBordComputerHsmTarget.writeBooleanToDatapool((int)10537, (boolean)false);
            return;
        }
        float f = carBCTemperature.getTemperatureValue();
        ASLCarBordComputerHsmTarget.writeBooleanToDatapool((int)10537, (boolean)ASLCarBordComputerHsmTarget.checkIfTemperatureIsInRangeOil((float)f, (int)n2));
        f = ASLCarBordComputerHsmTarget.checkTemperatureRangeOil((float)f, (int)n2);
        ASLCarBordComputerHsmTarget.writeIntegerToDatapool((int)10535, (int)((int)f));
    }

    private static boolean checkIfTemperatureIsInRangeOil(float f, int n) {
        return !(n == 0 ? f < 50.0f || f > 150.0f : n == 1 && (f < 120.0f || f > 310.0f));
    }

    private static float checkTemperatureRangeOil(float f, int n) {
        if (n == 0) {
            if (f < 50.0f) {
                f = 50.0f;
            } else if (f > 150.0f) {
                f = 150.0f;
            }
        } else if (n == 1) {
            if (f < 120.0f) {
                f = 120.0f;
            } else if (f > 310.0f) {
                f = 310.0f;
            }
        }
        return f;
    }

    public void dsiCarKombiUpdateBCCoolantTemperature(CarBCTemperature carBCTemperature, int n) {
        int n2;
        if (this.isTraceEnabled()) {
            this.trace().append((String)"BC.cooleantTemp: ").append((float)carBCTemperature.temperatureValue).append((String)", unit").append((int)carBCTemperature.temperatureUnit).log();
        }
        if ((n2 = carBCTemperature.getTemperatureUnit()) == 0) {
            ASLCarBordComputerHsmTarget.writeIntegerToDatapool((int)10568, (int)50);
            ASLCarBordComputerHsmTarget.writeIntegerToDatapool((int)10569, (int)130);
        } else {
            ASLCarBordComputerHsmTarget.writeIntegerToDatapool((int)10570, (int)120);
            ASLCarBordComputerHsmTarget.writeIntegerToDatapool((int)10571, (int)280);
        }
        ASLCarBordComputerHsmTarget.writeIntegerToDatapool((int)10539, (int)(n2 == 0 ? 0 : 1));
        if (carBCTemperature.getState() != 1) {
            ASLCarBordComputerHsmTarget.writeBooleanToDatapool((int)10540, (boolean)false);
            return;
        }
        float f = carBCTemperature.getTemperatureValue();
        ASLCarBordComputerHsmTarget.writeBooleanToDatapool((int)10540, (boolean)ASLCarBordComputerHsmTarget.checkIfTemperatureIsInRangeCoolant((float)f, (int)n2));
        f = ASLCarBordComputerHsmTarget.checkTemperatureRangeCoolant((float)f, (int)n2);
        ASLCarBordComputerHsmTarget.writeIntegerToDatapool((int)10538, (int)((int)f));
    }

    private static boolean checkIfTemperatureIsInRangeCoolant(float f, int n) {
        return !(n == 0 ? f < 50.0f || f > 130.0f : n == 1 && (f < 120.0f || f > 280.0f));
    }

    private static float checkTemperatureRangeCoolant(float f, int n) {
        if (n == 0) {
            if (f < 50.0f) {
                f = 50.0f;
            } else if (f > 130.0f) {
                f = 130.0f;
            }
        } else if (n == 1) {
            if (f < 120.0f) {
                f = 120.0f;
            } else if (f > 280.0f) {
                f = 280.0f;
            }
        }
        return f;
    }

    public void dsiCarKombiUpdateBCViewOptions(BCViewOptions bCViewOptions, int n) {
        if (bCViewOptions.getCycleGeneral().getState() == 1 && bCViewOptions.getCycleGeneral().getReason() == 5) {
            if (this.data.getDistance().getDistanceUnit() == 0) {
                this.info().append((String)"distance.km=").append((double)this.data.getDistance().getDistanceValue()).log();
            } else {
                this.info().append((String)"distance.mi=").append((double)this.data.getDistance().getDistanceValue()).log();
            }
        }
        this.setDataPoolViewOption((int)10541, (int)10537, (CarViewOption)bCViewOptions.getOilTemperatureValue());
        this.setDataPoolViewOption((int)10542, (int)10540, (CarViewOption)bCViewOptions.getCoolantTemperature());
        if (bCViewOptions.getOilTemperatureValue().getState() != 0) {
            if (!this.dsiOilNotificationDone) {
                this.dsiOilNotificationDone = true;
                this.dsiCarKombi.setNotification((int)64, (DSIListener)this.dsiCarkombiListener);
            }
        } else if (this.dsiOilNotificationDone) {
            this.dsiOilNotificationDone = false;
            this.dsiCarKombi.clearNotification((int)64, (DSIListener)this.dsiCarkombiListener);
        }
        if (bCViewOptions.getCoolantTemperature().getState() != 0) {
            if (!this.dsiCoolantNotificationDone) {
                this.dsiCoolantNotificationDone = true;
                this.dsiCarKombi.setNotification((int)63, (DSIListener)this.dsiCarkombiListener);
            }
        } else if (this.dsiCoolantNotificationDone) {
            this.dsiCoolantNotificationDone = false;
            this.dsiCarKombi.clearNotification((int)63, (DSIListener)this.dsiCarkombiListener);
        }
        this.tankLevel1Available = bCViewOptions.tankLevel1.getState() == 2;
        ASLCarBordComputerHsmTarget.writeBooleanToDatapool((int)10606, (boolean)this.tankLevel1Available);
        this.updateASTAServiceState((BCViewOptions)bCViewOptions);
        switch (bCViewOptions.getConfiguration().getPrimaryEngineType()) {
            case 0: 
            case 5: {
                this.primaryEngineType = 0;
                this.getBordComputerServiceListener().updatePrimaryEngineType((int)this.primaryEngineType);
                break;
            }
            case 1: 
            case 6: 
            case 7: {
                this.primaryEngineType = 1;
                this.getBordComputerServiceListener().updatePrimaryEngineType((int)this.primaryEngineType);
                break;
            }
            case 9: {
                this.primaryEngineType = 5;
                this.getBordComputerServiceListener().updatePrimaryEngineType((int)this.primaryEngineType);
                break;
            }
            case 2: 
            case 8: {
                this.primaryEngineType = 3;
                this.getBordComputerServiceListener().updatePrimaryEngineType((int)this.primaryEngineType);
                break;
            }
            case 3: {
                this.primaryEngineType = 4;
                this.getBordComputerServiceListener().updatePrimaryEngineType((int)this.primaryEngineType);
                break;
            }
        }
        switch (bCViewOptions.getConfiguration().getSecondaryEngineType()) {
            case 0: 
            case 5: {
                this.secondaryEngineType = 0;
                this.getBordComputerServiceListener().updateSecondaryEngineType((int)this.secondaryEngineType);
                break;
            }
            case 1: 
            case 6: 
            case 7: {
                this.secondaryEngineType = 1;
                this.getBordComputerServiceListener().updateSecondaryEngineType((int)this.secondaryEngineType);
                break;
            }
            case 9: {
                this.secondaryEngineType = 5;
                this.getBordComputerServiceListener().updateSecondaryEngineType((int)this.secondaryEngineType);
                break;
            }
            case 2: 
            case 8: {
                this.secondaryEngineType = 3;
                this.getBordComputerServiceListener().updateSecondaryEngineType((int)this.secondaryEngineType);
                break;
            }
            case 3: {
                this.secondaryEngineType = 4;
                this.getBordComputerServiceListener().updateSecondaryEngineType((int)this.secondaryEngineType);
                break;
            }
        }
        this.bcViewOptions = bCViewOptions;
        this.getBordComputerServiceListener().updateAvailableStatusRange((boolean)this.getAvailableStatusRange());
        this.getBordComputerServiceListener().updateAvailableStatusTripAverageConsumption((boolean)this.getAvailableStatusTripAverageConsumption());
        this.getBordComputerServiceListener().updateAvailableStatusTripGeneral((boolean)this.getAvailableStatusTripGeneral());
    }

    private void setDataPoolViewOption(int n, int n2, CarViewOption carViewOption) {
        if (carViewOption == null) {
            return;
        }
        boolean bl = true;
        boolean bl2 = true;
        if (carViewOption.getState() == 0) {
            bl2 = false;
            bl = false;
        } else if (carViewOption.getState() == 1) {
            bl2 = false;
        }
        ASLCarBordComputerHsmTarget.writeBooleanToDatapool((int)n, (boolean)bl);
        ASLCarBordComputerHsmTarget.writeBooleanToDatapool((int)n2, (boolean)bl2);
    }

    public CarLogger getCarLogger() {
        return this;
    }

    public DSICarEco getDsiCarEco() {
        return this.dsiCarEco;
    }

    private ConsumerController getConsumerListController() {
        if (this._consumerListController == null) {
            this._consumerListController = new ConsumerController((ConsumerListContext)this);
        }
        return this._consumerListController;
    }

    private ConsumerListConsumptionController getConsumerListConsumptionController() {
        if (this._consumerListConsuptionController == null) {
            this._consumerListConsuptionController = new ConsumerListConsumptionController((ConsumerListContext)this);
        }
        return this._consumerListConsuptionController;
    }

    public ConsumerListController getConsumerListController(int n) {
        ConsumerListController consumerListController;
        switch (n) {
            case 0: {
                consumerListController = this.getConsumerListController();
                break;
            }
            case 1: {
                consumerListController = this.getConsumerListConsumptionController();
                break;
            }
            default: {
                throw new UnsupportedOperationException();
            }
        }
        return consumerListController;
    }

    private int evaluateBordComputerServiceState(CarViewOption carViewOption) {
        if (carViewOption == null) {
            return 1;
        }
        switch (carViewOption.getState()) {
            case 0: {
                return 1;
            }
            case 1: {
                return 2;
            }
            case 2: {
                return 3;
            }
        }
        return 0;
    }

    public int getASTAServiceState() {
        return this.currentAstaState;
    }

    private BordComputerServiceListener getBordComputerServiceListener() {
        return (BordComputerServiceListener)ServiceFactory.getInstance().getServiceProviderRegistry().getServiceListener((Class)(class$de$vw$mib$asl$api$car$bordcomputer$BordComputerServiceListener == null ? (class$de$vw$mib$asl$api$car$bordcomputer$BordComputerServiceListener = ASLCarBordComputerHsmTarget.class$((String)"de.vw.mib.asl.api.car.bordcomputer.BordComputerServiceListener")) : class$de$vw$mib$asl$api$car$bordcomputer$BordComputerServiceListener));
    }

    private void updateASTAServiceState(BCViewOptions bCViewOptions) {
        int n = this.evaluateBordComputerServiceState((CarViewOption)bCViewOptions.getAstaMFA());
        if (this.currentAstaState != n) {
            this.currentAstaState = n;
            BordComputerServiceListener bordComputerServiceListener = this.getBordComputerServiceListener();
            if (bordComputerServiceListener != null) {
                bordComputerServiceListener.updateASTAServiceState((int)this.currentAstaState);
            }
        }
    }

    private ArrayList createClientApiBCList(CarBCMenuValueHolder[] carBCMenuValueHolderArray) {
        if (carBCMenuValueHolderArray != null && carBCMenuValueHolderArray.length > 0) {
            ArrayList arrayList = new ArrayList();
            for (int i = 0; i < carBCMenuValueHolderArray.length; ++i) {
                arrayList.add(new int[]{carBCMenuValueHolderArray[i].value, carBCMenuValueHolderArray[i].valueDecimal, carBCMenuValueHolderArray[i].itemUnit});
            }
            return arrayList;
        }
        return null;
    }

    public ArrayList getBCMenu1() {
        return this.BCMENU1_COLLECTOR_CLIENT;
    }

    public ArrayList getBCMenu2() {
        return this.BCMENU2_COLLECTOR_CLIENT;
    }

    public ArrayList getBCMenu3() {
        return this.BCMENU3_COLLECTOR_CLIENT;
    }

    public int getPrimaryEngineType() {
        return this.primaryEngineType;
    }

    public boolean getAvailableStatusRange() {
        return this.bcViewOptions.getCurrentRange1().getState() == 2;
    }

    public boolean getAvailableStatusTripGeneral() {
        return this.bcViewOptions.getShortTermGeneral().getState() == 2;
    }

    public boolean getAvailableStatusTripAverageConsumption() {
        return this.bcViewOptions.getShortTermAverageConsumption1().getState() == 2;
    }

    public int getSecondaryEngineType() {
        return this.secondaryEngineType;
    }

    public void dsiCarTimeUnitsLanguageUpdateDistanceUnit(int n, int n2) {
        this.currentDistanceUnit = n;
        if (1 == n) {
            ServiceManager.aslPropertyManager.valueChangedInteger((int)10848, (int)1);
        } else {
            ServiceManager.aslPropertyManager.valueChangedInteger((int)10848, (int)0);
        }
    }

    static /* synthetic */ Class class$(String string) {
        try {
            return Class.forName((String)string);
        }
        catch (ClassNotFoundException classNotFoundException) {
            throw new NoClassDefFoundError(classNotFoundException.getMessage());
        }
    }

    static {
        MAX_VALUE_INT_BC = 65535;
        MAX_VALUE_DOUBLE_BC = 6553.5;
    }
}
