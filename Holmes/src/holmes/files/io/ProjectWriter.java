package holmes.files.io;

import holmes.utilities.DiagnosticLog;

import java.awt.Point;
import java.io.BufferedWriter;
import java.nio.charset.StandardCharsets;
import java.io.IOException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.text.DateFormat;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;

import holmes.darkgui.GUIManager;
import holmes.darkgui.LanguageManager;
import holmes.petrinet.data.*;
import holmes.petrinet.elements.*;
import holmes.petrinet.elements.Arc.TypeOfArc;
import holmes.petrinet.functions.FunctionContainer;
import holmes.utilities.Tools;
import holmes.varia.Check;

/**
 * Klasa odpowiedzialna za zapis projektu do pliku. Zapisuje między innymi: dane sieci (miejsca, tranzycje
 * oraz łuki), inwarianty, zbiory MCT i inne.
 */
public class ProjectWriter {
	private static final GUIManager overlord = GUIManager.getDefaultGUIManager();
	private static final LanguageManager lang = GUIManager.getLanguageManager();
	private final PetriNet projectCore;
	private final ArrayList<Place> places ;
	private final ArrayList<Transition> transitions;
	private final ArrayList<MetaNode> metaNodes;
	private final ArrayList<Arc> arcs;
	private final ArrayList<ArrayList<Integer>> t_invariantsMatrix;
	private final ArrayList<String> t_invariantsNames;
	private final ArrayList<ArrayList<Integer>> p_invariantsMatrix;
	private final ArrayList<String> p_invariantsNames;
	private final ArrayList<ArrayList<Transition>> mctData;
	private final ArrayList<String> mctNames;
    private final ProjectStateIO stateIO;
    private String writeError = "";
	private final ArrayList<SPNdataVector> firingRatesMatrix;
	private final ArrayList<SSAplacesVector> ssaMatrix;
	
	private final String newline = "\n";

	private boolean XTPNdataMode = false; //jeśli true, to znaczy, że zapisujemy sieć XTPN
	
	/**
	 * Konstruktor obiektu klasy ProjectWriter.
	 */
	public ProjectWriter() {
		projectCore = overlord.getWorkspace().getProject();
		places = projectCore.getPlaces();
		transitions = projectCore.getTransitions();
		metaNodes = projectCore.getMetaNodes();
		arcs = projectCore.getArcs();
		
		t_invariantsMatrix = projectCore.getT_InvMatrix();
		t_invariantsNames = projectCore.accessT_InvDescriptions();
		p_invariantsMatrix = projectCore.getP_InvMatrix();
		p_invariantsNames = projectCore.accessP_InvDescriptions();
		mctData = projectCore.getMCTMatrix();
		mctNames = projectCore.accessMCTnames();
        stateIO = new ProjectStateIO(projectCore);
		firingRatesMatrix = projectCore.accessFiringRatesManager().accessSPNmatrix();
		ssaMatrix = projectCore.accessSSAmanager().accessSSAmatrix();
	}

    public String getWriteError() { return writeError; }

	/**
	 * Główna metoda odpowiedzialna za zapis pliku projektu.
	 * @return true po zapisie i zamknięciu wszystkich bloków oraz podmianie pliku.
	 */
	public boolean writeProject(String filepath) {
		var trace = DiagnosticLog.start("project.save", "type=" + projectCore.getProjectType()
				+ " places=" + places.size() + " transitions=" + transitions.size() + " arcs=" + arcs.size());
		String phase = "validation";
		writeError = "";
        Path temporary = null;
		try {
            if (!places.equals(projectCore.getPlaces()) || !transitions.equals(projectCore.getTransitions()))
                throw new IOException("The network changed. Start Save again.");
            stateIO.validate();
            for (int i = 0; i < transitions.size(); i++) {
                if (transitions.get(i) instanceof TransitionXTPN x)
                    x.timing().validate("t" + i);
            }
			XTPNdataMode = projectCore.getProjectType() == PetriNet.GlobalNetType.XTPN;

            var profiles = XTPNdataMode ? ProjectProfileIO.forSave(projectCore, transitions) : null;
			phase = "target";
			Path target = Path.of(filepath).toAbsolutePath();
			if (Files.exists(target)) {
				target = target.toRealPath();
				if (!Files.isRegularFile(target) || !Files.isWritable(target))
					throw new IOException("Cannot overwrite " + target);
			}

			// Nie otwieraj ostatniej dobrej kopii do zapisu, dopóki nie mamy kompletnego projektu.
			temporary = Files.createTempFile(target.getParent(), ".holmes-", ".tmp");
			phase = "write";
			if (!writeContents(temporary, profiles))
				throw new IOException("Incomplete project. The file was not saved: " + target);
			phase = "replace";
			try {
				Files.move(temporary, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
			} catch (AtomicMoveNotSupportedException ex) {
				Files.move(temporary, target, StandardCopyOption.REPLACE_EXISTING);
			}
			temporary = null;
			trace.success("");
			return true;
		} catch (Exception e) {
			trace.fail("phase=" + phase, e);
            writeError = e.getMessage() == null ? e.toString() : e.getMessage();
            overlord.log(lang.getText("LOGentry00226exception") + "\n" + writeError, "error", true);
			return false;
		} finally {
			if (temporary != null) {
				try {
					Files.deleteIfExists(temporary);
				} catch (IOException e) {
					overlord.log("Cannot remove temporary file: " + temporary, "warning", true);
				}
			}
		}
	}

	private boolean writeContents(Path file, TransitionProfiles.Snapshot profiles) throws IOException {
        try (BufferedWriter bw = Files.newBufferedWriter(file, StandardCharsets.UTF_8)) {
			String projName = projectCore.getName();
			DateFormat dateFormat = new SimpleDateFormat("yyyy/MM/dd HH:mm:ss");
			Date date = new Date();
			bw.write("Project name: "+projName+newline);
			bw.write("Date: "+dateFormat.format(date)+newline);
			bw.write("Net type: "+projectCore.getProjectType()+newline);
			
			bw.write("<Project blocks>"+newline);
			bw.write("  <Subnets>"+newline);
			bw.write("  <InvariantsData>"+newline);
			bw.write("  <PlaceInvData>"+newline);
			bw.write("  <MCT data>"+newline);
			bw.write("  <StatesMatrix>"+newline);
            if (XTPNdataMode) bw.write("  <StatesXTPNMatrix>" + newline);
            bw.write("  <StateManagerSelection>" + newline);
            if (profiles != null) bw.write("  <" + ProjectProfileIO.HEADER + ">" + newline);
			bw.write("  <FunctionsData>"+newline);
			bw.write("  <FiringRatesData>"+newline);
			bw.write("  <SSAmatrix>"+newline);
			bw.write("</Project blocks>"+newline);
			
			bw.write("<Net data>"+newline);
			bw.write("<ID generator state:"+IdGenerator.getCurrentValues()+">"+newline);
			boolean statusNet = saveNetwork(bw);
			bw.write("<Net data end>"+newline);
			
			bw.write("<Invariants data>"+newline);
			boolean statusInv = saveT_Invariants(bw);
			bw.write("<Invariants data end>"+newline);
			
			bw.write("<PlaceInv data>"+newline);
			boolean statusPInv = saveP_Invariants(bw);
			bw.write("<PlaceInv data end>"+newline);
			
			bw.write("<MCT data>"+newline);
			boolean statusMCT = saveMCT(bw);
			bw.write("<MCT data end>"+newline);
			
            stateIO.writeRows(bw, false);
            if (XTPNdataMode) stateIO.writeRows(bw, true);

			bw.write("<Firing rates data>"+newline);
			boolean statusFR = saveFiringRates(bw);
			bw.write("<Firing rates data end>"+newline);
			
			bw.write("<SSA vectors data>"+newline);
			boolean statusSSA = saveSSAvectors(bw);
			bw.write("<SSA vectors data end>"+newline);
            stateIO.writeSelection(bw);
            if (profiles != null) ProjectProfileIO.write(bw, profiles);

			overlord.log("*******************************************************","text", true);
			overlord.log(lang.getText("PW_entry001")+" "+statusNet, "text", true);
			overlord.log(lang.getText("PW_entry002")+" "+(statusInv && t_invariantsMatrix != null && !t_invariantsMatrix.isEmpty()), "text", true);
			overlord.log(lang.getText("PW_entry003")+" "+(statusPInv && p_invariantsMatrix != null && !p_invariantsMatrix.isEmpty()), "text", true);
			overlord.log(lang.getText("PW_entry004")+" "+(statusMCT && mctData != null && !mctData.isEmpty()), "text", true);
            overlord.log(lang.getText("PW_entry005") + true, "text", true);
            overlord.log(lang.getText("PW_entry006") + XTPNdataMode, "text", true);
			overlord.log(lang.getText("PW_entry007")+" "+statusFR, "text", true);
			overlord.log(lang.getText("PW_entry008")+" "+statusSSA, "text", true);
			overlord.log("*******************************************************","text", true);

            return statusNet && statusInv && statusPInv && statusMCT && statusFR && statusSSA;
		}
	}

	/** Jawna para DOUBLE oraz niezależne przeciwne NORMAL ze starszych importerów. */
	private String directedSuffix(Arc arc) {
		if (arc.isDoubleArc())
			return "_DIRECTED";
		if (arc.getEndLocation() == null || arc.getArcType() != TypeOfArc.NORMAL || arc.getPairedArc() != null)
			return "";
		for (Arc other : arc.getEndLocation().getOutArcs()) {
			if (other.getEndLocation() == arc.getStartLocation() && other.getArcType() == TypeOfArc.NORMAL
					&& other.getPairedArc() == null)
				return "_DIRECTED";
		}
		return "";
	}

	/**
	 * Metoda realizująca zapis danych o strukturze sieci do pliku projektu.
	 * @param bw (<b>BufferedWriter</b>) obiekt zapisujący.
	 * @return (<b>boolean</b>) - true, jeśli wszystko się udało.
	 */
	private boolean saveNetwork(BufferedWriter bw) {
		try {
			//ZAPIS MIEJSCA:
			int sp = 2;
			int placesNumber = places.size();
			bw.write(spaces(sp)+"<Places: "+placesNumber+">"+newline);
			for(int p=0; p<placesNumber; p++) {
				sp = 4;
				Place place = places.get(p);
				bw.write(spaces(sp)+"<Place: "+p+">"+newline);
				sp = 6;
				bw.write(spaces(sp)+"<Place gID:"+place.getID()+">"+newline); //gID
				bw.write(spaces(sp)+"<Place name:"+place.getName()+">"+newline);  //nazwa

				bw.write(spaces(sp)+"<Place comment:"+Tools.convertToCode(place.getComment())+">"+newline); //komentarz
				bw.write(spaces(sp)+"<Place tokens:"+place.getTokensNumber()+">"+newline); //tokeny
				bw.write(spaces(sp)+"<Place SSAvalue:"+place.getSSAvalue()+">"+newline); //SSA value
				bw.write(spaces(sp)+"<Place SSAconcStatus:"+place.isSSAconcentration()+">"+newline); //czy SSA mole czy koncentracja w roztworze

				if(XTPNdataMode) {
					//bw.write(spaces(sp) + "<Place XTPN status:" + ((PlaceXTPN)place).isXTPNplace() + ">" + newline); //czy to miejsce XTPN?
					bw.write(spaces(sp) + "<Place XTPN gammaMode:" + ((PlaceXTPN)place).isGammaModeActive() + ">" + newline); //czy gamma włączone
					bw.write(spaces(sp) + "<Place XTPN gammaVisible:" + ((PlaceXTPN)place).isGammaRangeVisible() + ">" + newline); //czy gamma widoczne
					bw.write(spaces(sp) + "<Place XTPN gammaMin:" + ((PlaceXTPN)place).getGammaMinValue() + ">" + newline); //gamma minimum
					bw.write(spaces(sp) + "<Place XTPN gammaMax:" + ((PlaceXTPN)place).getGammaMaxValue() + ">" + newline); //gamma maximum
					bw.write(spaces(sp) + "<Place XTPN fractionSize:" + ((PlaceXTPN)place).getFractionForPlaceXTPN() + ">" + newline); //dokładność po przecinku

					bw.write(spaces(sp) + "<Place XTPN multiset"); //multisetK
					for (int token = 0; token < ((PlaceXTPN)place).accessMultiset().size(); token++) {
						bw.write(":" + ((PlaceXTPN)place).accessMultiset().get(token)); //tokeny
					}
					bw.write(">" + newline); //tokeny
				}

				bw.write(spaces(sp)+"<Place invisible:"+place.isInvisible()+">"+newline);
				bw.write(spaces(sp)+"<Place colored:"+place.isColored+">"+newline);
				if(place instanceof PlaceColored) {
					bw.write(spaces(sp)+"<Place colors:"
							+((PlaceColored)place).getColorTokensNumber(0)+";"
							+((PlaceColored)place).getColorTokensNumber(1)+";"
							+((PlaceColored)place).getColorTokensNumber(2)+";"
							+((PlaceColored)place).getColorTokensNumber(3)+";"
							+((PlaceColored)place).getColorTokensNumber(4)+";"
							+((PlaceColored)place).getColorTokensNumber(5)+">"+newline);
				}
				bw.write(spaces(sp)+"<Location data"+">"+newline);
				sp = 8;
				bw.write(spaces(sp)+"<Place portal status:"+place.isPortal()+">"+newline);

				int elLocations = place.getElementLocations().size();
				bw.write(spaces(sp)+"<Place locations:"+elLocations+">"+newline);
				for(int e=0; e<elLocations; e++) {
					sp = 10;
					ElementLocation eLoc = place.getElementLocations().get(e);
					int sheetId = eLoc.getSheetID();
					int pointX = eLoc.getPosition().x;
					int pointY = eLoc.getPosition().y;
					bw.write(spaces(sp)+"<Place location data sheet/x/y/elIndex:"+sheetId+";"+pointX+";"+pointY+";"+e+">"+newline); //sheetID/x/y
					
					ElementLocation nameLoc = place.getTextsLocations(GUIManager.locationMoveType.NAME).get(e);
					sheetId = nameLoc.getSheetID();
					pointX = nameLoc.getPosition().x;
					pointY = nameLoc.getPosition().y;
					bw.write(spaces(sp)+"<Place name offset data sheet/x/y/elIndex:"+sheetId+";"+pointX+";"+pointY+";"+e+">"+newline); //sheetID/x/y

					if(XTPNdataMode) {
						try {
							ElementLocation gammaLoc = place.getTextsLocations(GUIManager.locationMoveType.GAMMA).get(e);
							sheetId = gammaLoc.getSheetID();
							pointX = gammaLoc.getPosition().x;
							pointY = gammaLoc.getPosition().y;
							bw.write(spaces(sp) + "<Place gamma offset data sheet/x/y/elIndex:" + sheetId + ";" + pointX + ";" + pointY + ";" + e + ">" + newline); //sheetID/x/y
						} catch (Exception exc) {
							overlord.log(lang.getText("LOGentry00227exception_1")+" "
									+place.getName()+ " "+lang.getText("LOGentry00227exception_2"), "error", true);
							return false;
						}
					}
				}
				sp = 6;
				bw.write(spaces(sp)+"<Location data block end"+">"+newline);
				sp = 4;
				bw.write(spaces(sp)+"<EOP"+">"+newline);
			}
			sp = 2;
			bw.write(spaces(sp)+"<Places data block end"+">"+newline);
			
			//ZAPIS TRANZYCJI:
			
			int transNumber = transitions.size();
			bw.write(spaces(sp)+"<Transitions: "+transNumber+">"+newline);
			for(int t=0; t<transNumber; t++) {
				sp = 4;
				Transition trans = transitions.get(t);
				bw.write(spaces(sp)+"<Transition: "+t+">"+newline);
				sp = 6;
				bw.write(spaces(sp)+"<Transition gID:"+trans.getID()+">"+newline); //gID
				bw.write(spaces(sp)+"<Transition type:"+trans.getTransType()+">"+newline); //typ
				bw.write(spaces(sp)+"<Transition name:"+trans.getName()+">"+newline);  //nazwa
				bw.write(spaces(sp)+"<Transition comment:"+Tools.convertToCode(trans.getComment())+">"+newline); //komentarz
				bw.write(spaces(sp)+"<Transition eft:"+trans.timeExtension.getEFT()+">"+newline); //TPN eft
				bw.write(spaces(sp)+"<Transition lft:"+trans.timeExtension.getLFT()+">"+newline); //TPN lft
				bw.write(spaces(sp)+"<Transition duration:"+trans.timeExtension.getDPNduration()+">"+newline); //DPN duration value
				bw.write(spaces(sp)+"<Transition TPN status:"+trans.timeExtension.isTPN()+">"+newline); //is TPN active?
				bw.write(spaces(sp)+"<Transition DPN status:"+trans.timeExtension.isDPN()+">"+newline); //is DPN active?
				bw.write(spaces(sp)+"<Transition function flag:"+trans.fpnExtension.isFunctional()+">"+newline); //is functional?

				if(XTPNdataMode) {
					//bw.write(spaces(sp)+"<Transition XTPN status:"+((TransitionXTPN)trans).isXTPNtransition()+">"+newline); //czy XTPN?
					bw.write(spaces(sp)+"<Transition XTPN alphaMode:"+((TransitionXTPN)trans).isAlphaModeActive()+">"+newline); //czy alpha włączone
					bw.write(spaces(sp)+"<Transition XTPN alphaVisible:"+((TransitionXTPN)trans).isAlphaRangeVisible()+">"+newline); //czy alpha widoczne
					bw.write(spaces(sp)+"<Transition XTPN alphaMin:"+((TransitionXTPN)trans).getAlphaMinValue()+">"+newline); //alpha minimum
					bw.write(spaces(sp)+"<Transition XTPN alphaMax:"+((TransitionXTPN)trans).getAlphaMaxValue()+">"+newline); //alpha maximum
					bw.write(spaces(sp)+"<Transition XTPN betaMode:"+((TransitionXTPN)trans).isBetaModeActive()+">"+newline); //czy beta włączone
					bw.write(spaces(sp)+"<Transition XTPN betaVisible:"+((TransitionXTPN)trans).isBetaRangeVisible()+">"+newline); //czy beta widoczne
					bw.write(spaces(sp)+"<Transition XTPN betaMin:"+((TransitionXTPN)trans).getBetaMinValue()+">"+newline); //beta minimum
					bw.write(spaces(sp)+"<Transition XTPN betaMax:"+((TransitionXTPN)trans).getBetaMaxValue()+">"+newline); //beta maximum
					bw.write(spaces(sp)+"<Transition XTPN tauVisible:"+((TransitionXTPN)trans).isTauTimerVisible()+">"+newline); //czy beta widoczne
					bw.write(spaces(sp)+"<Transition XTPN massAction:"+((TransitionXTPN)trans).isMassActionKineticsActiveXTPN()+">"+newline); //mass-action
					bw.write(spaces(sp)+"<Transition XTPN fractionSize:"+((TransitionXTPN)trans).getFraction_xTPN()+">"+newline); //dokładność po przecinku
					bw.write(spaces(sp)+"<Transition XTPN immediate:"+((TransitionXTPN)trans).isImmediateXTPN()+">"+newline); //czy immediate (dla classXTPN)
				}

                bw.write(spaces(sp)+"<Transition invisible:"+trans.isInvisible()+">"+newline);
                bw.write(spaces(sp)+"<Transition knockout:"+trans.isKnockedOut()+">"+newline);
				bw.write(spaces(sp)+"<Transition colored:"+trans.isColored()+">"+newline); //is colored?
				if(trans instanceof TransitionColored) {
					bw.write(spaces(sp)+"<Transition colors threshold:"
							+((TransitionColored)trans).getRequiredColoredTokens(0)+";"
							+((TransitionColored)trans).getRequiredColoredTokens(1)+";"
							+((TransitionColored)trans).getRequiredColoredTokens(2)+";"
							+((TransitionColored)trans).getRequiredColoredTokens(3)+";"
							+((TransitionColored)trans).getRequiredColoredTokens(4)+";"
							+((TransitionColored)trans).getRequiredColoredTokens(5)+">"+newline);
				}
				
				bw.write(spaces(sp)+"<Location data"+">"+newline);
				sp = 8;
				bw.write(spaces(sp)+"<Transition portal status:"+trans.isPortal()+">"+newline);
				int elLocations = trans.getElementLocations().size();
				bw.write(spaces(sp)+"<Transition locations:"+elLocations+">"+newline);
				for(int e=0; e<elLocations; e++) {
					sp = 10;
					ElementLocation eLoc = trans.getElementLocations().get(e);
					int sheetId = eLoc.getSheetID();
					int pointX = eLoc.getPosition().x;
					int pointY = eLoc.getPosition().y;
					bw.write(spaces(sp)+"<Transition location data sheet/x/y/elIndex:"+sheetId+";"+pointX+";"+pointY+";"+e+">"+newline); //sheetID/x/y
					
					ElementLocation nameLoc = trans.getTextsLocations(GUIManager.locationMoveType.NAME).get(e);
					sheetId = nameLoc.getSheetID();
					pointX = nameLoc.getPosition().x;
					pointY = nameLoc.getPosition().y;
					bw.write(spaces(sp)+"<Transition name offset data sheet/x/y/elIndex:"+sheetId+";"+pointX+";"+pointY+";"+e+">"+newline); //sheetID/x/y

					if(XTPNdataMode) {
						try {
							ElementLocation alphaLoc = trans.getTextsLocations(GUIManager.locationMoveType.ALPHA).get(e);
							sheetId = alphaLoc.getSheetID();
							pointX = alphaLoc.getPosition().x;
							pointY = alphaLoc.getPosition().y;
							bw.write(spaces(sp)+"<Transition alpha offset data sheet/x/y/elIndex:"+sheetId+";"+pointX+";"+pointY+";"+e+">"+newline); //sheetID/x/y
						} catch (Exception exc) {
							overlord.log(lang.getText("LOGentry00228exception_1")+" "+trans.getName()
									+" "+lang.getText("LOGentry00228exception_2"), "error", true);
							return false;
						}

						try {
							ElementLocation betaLoc = trans.getTextsLocations(GUIManager.locationMoveType.BETA).get(e);
							sheetId = betaLoc.getSheetID();
							pointX = betaLoc.getPosition().x;
							pointY = betaLoc.getPosition().y;
							bw.write(spaces(sp)+"<Transition beta offset data sheet/x/y/elIndex:"+sheetId+";"+pointX+";"+pointY+";"+e+">"+newline); //sheetID/x/y
						} catch (Exception exc) {
							overlord.log(lang.getText("LOGentry00229exception_1")+ " "+trans.getName()
									+ lang.getText("LOGentry00229exception_2"), "error", true);
							return false;
						}

						try {
							ElementLocation betaLoc = trans.getTextsLocations(GUIManager.locationMoveType.TAU).get(e);
							sheetId = betaLoc.getSheetID();
							pointX = betaLoc.getPosition().x;
							pointY = betaLoc.getPosition().y;
							bw.write(spaces(sp)+"<Transition tau offset data sheet/x/y/elIndex:"+sheetId+";"+pointX+";"+pointY+";"+e+">"+newline); //sheetID/x/y
						} catch (Exception exc) {
							overlord.log(lang.getText("LOGentry00230exception_1")+ " "+trans.getName()+ " "
									+lang.getText("LOGentry00230exception_2"), "error", true);
							return false;
						}
					}
				}
				sp = 6;
				bw.write(spaces(sp)+"<Location data block end"+">"+newline);
				sp = 4;
				bw.write(spaces(sp)+"<EOT"+">"+newline);
			}
			sp = 2;
			bw.write(spaces(sp)+"<Transitions data block end"+">"+newline);
			
			//ZAPIS META-WĘZŁÓW:
			
			int metaNumber = metaNodes.size();
			bw.write(spaces(sp)+"<MetaNodes: "+metaNumber+">"+newline);
			for(int t=0; t<metaNumber; t++) {
				sp = 4;
				MetaNode metanode = metaNodes.get(t);
				bw.write(spaces(sp)+"<MetaNode: "+t+">"+newline);
				sp = 6;
				bw.write(spaces(sp)+"<MetaNode gID:"+metanode.getID()+">"+newline); //gID
				bw.write(spaces(sp)+"<MetaNode type:"+metanode.getMetaType()+">"+newline); //typ
				bw.write(spaces(sp)+"<MetaNode name:"+metanode.getName()+">"+newline);  //nazwa
				bw.write(spaces(sp)+"<MetaNode comment:"+Tools.convertToCode(metanode.getComment())+">"+newline); //komentarz
				bw.write(spaces(sp)+"<MetaNode representedSheet:"+metanode.getRepresentedSheetID()+">"+newline); //sheet którego dotyczy
				bw.write(spaces(sp)+"<Location data>"+newline);
				sp = 8;
				int elLocations = metanode.getElementLocations().size();
				bw.write(spaces(sp)+"<MetaNode locations:"+elLocations+">"+newline);
				for(int e=0; e<elLocations; e++) {
					sp = 10;
					ElementLocation eLoc = metanode.getElementLocations().get(e);
					int sheetId = eLoc.getSheetID();
					int pointX = eLoc.getPosition().x;
					int pointY = eLoc.getPosition().y;
					bw.write(spaces(sp)+"<MetaNode location data sheet/x/y/elIndex:"+sheetId+";"+pointX+";"+pointY+";"+e+">"+newline); //sheetID/x/y
					
					ElementLocation nameLoc = metanode.getTextsLocations(GUIManager.locationMoveType.NAME).get(e);
					sheetId = nameLoc.getSheetID();
					pointX = nameLoc.getPosition().x;
					pointY = nameLoc.getPosition().y;
					bw.write(spaces(sp)+"<MetaNode name offset data sheet/x/y/elIndex:"+sheetId+";"+pointX+";"+pointY+";"+e+">"+newline); //sheetID/x/y
				}

				sp = 6;
				bw.write(spaces(sp)+"<Location data block end"+">"+newline);
				sp = 4;
				bw.write(spaces(sp)+"<EOT"+">"+newline);
			}
			sp = 2;
			bw.write(spaces(sp)+"<MetaNodes data block end"+">"+newline);
			
			//ŁUKI
			int savedArcs = 0;
			bw.write(spaces(sp)+"<Arcs data block"+">"+newline);
			sp=4;
			for(int p=0; p<placesNumber; p++) {
				Place place = places.get(p);
				int elLocations = place.getElementLocations().size();
				for(int e=0; e<elLocations; e++) { //wszystkie lokalizacje miejsca
					ElementLocation eLoc = place.getElementLocations().get(e);
					ArrayList<Arc> tmp_outgoingArcs = new ArrayList<>(eLoc.getOutArcs());
					ArrayList<Arc> metaOutArcs = eLoc.accessMetaOutArcs();
					tmp_outgoingArcs.addAll(metaOutArcs);
					//int arcsNumber = tmp_outgoingArcs.size();
					for (Arc arc : tmp_outgoingArcs) { //wszystkie łuki wyjściowe
						String arcType = "" + arc.getArcType();
						if(arc.arcXTPNbox.isXTPN())
							arcType = "XTPN";
						if(arc.arcXTPNbox.isXTPNinhibitor())
							arcType = "XINH";
						arcType += directedSuffix(arc);

						Node endNode = arc.getEndNode();
						if (endNode instanceof Transition) {
							String startLoc = "P" + p + "(" + e + ")";
							Transition endTransition = (Transition) endNode;
							int endNodeIndex = transitions.indexOf(endTransition);
							ElementLocation endNodeLocation = arc.getEndLocation();
							int endNodeLocationIndex = -1;
							for (int e2 = 0; e2 < endTransition.getElementLocations().size(); e2++) {
								if (endNodeLocation == endTransition.getElementLocations().get(e2)) {
									endNodeLocationIndex = e2;
									break;
								}
							}

							String endLoc = "T" + endNodeIndex + "(" + endNodeLocationIndex + ")";
							int weight = arc.getWeight();

							StringBuilder brokenLine = new StringBuilder();
							if (!arc.accessBreaks().isEmpty()) {
								brokenLine.append(";");
								for (Point point : arc.accessBreaks()) {
									brokenLine.append(point.x);
									brokenLine.append("-");
									brokenLine.append(point.y);
									brokenLine.append("x");
								}
								brokenLine = new StringBuilder(brokenLine.substring(0, brokenLine.length() - 1));
							} else {
								brokenLine.append(";99999-11111");
							}

							boolean isColored = arc.getArcType() == TypeOfArc.COLOR;

							String coloredWeights = arc.getColorWeight(0) + ":" + arc.getColorWeight(1) + ":" + arc.getColorWeight(2) + ":"
									+ arc.getColorWeight(3) + ":" + arc.getColorWeight(4) + ":" + arc.getColorWeight(5);

							if(isColored) {
								bw.write(spaces(sp) + "<Arc: " + arcType + "; " + startLoc + " -> " + endLoc + "; " + weight + ">" + brokenLine + ";" + isColored
										+ ";" + coloredWeights + newline);
							} else {
								bw.write(spaces(sp) + "<Arc: " + arcType + "; " + startLoc + " -> " + endLoc + "; " + weight + ">" + brokenLine + newline);
							}
							savedArcs++;
						} else if (endNode instanceof MetaNode) {
							String startLoc = "P" + p + "(" + e + ")";
							MetaNode endMetanode = (MetaNode) endNode;
							int endNodeIndex = metaNodes.indexOf(endMetanode);
							ElementLocation endNodeLocation = arc.getEndLocation();
							int endNodeLocationIndex = -1;
							for (int e2 = 0; e2 < endMetanode.getElementLocations().size(); e2++) {
								if (endNodeLocation == endMetanode.getElementLocations().get(e2)) {
									endNodeLocationIndex = e2;
									break;
								}
							}

							String endLoc = "M" + endNodeIndex + "(" + endNodeLocationIndex + ")";
							int weight = arc.getWeight();

							bw.write(spaces(sp) + "<Arc: " + arcType + "; " + startLoc + " -> " + endLoc + "; " + weight + ">" + newline);
							savedArcs++;
						}
					}
				}	
			}

			for(int t=0; t<transNumber; t++) {
				Transition trans = transitions.get(t);
				int elLocations = trans.getElementLocations().size();
				for(int e=0; e<elLocations; e++) { //wszystkie lokalizacje tranzycji
					ElementLocation eLoc = trans.getElementLocations().get(e);
					ArrayList<Arc> tmp_outgoingArcs = new ArrayList<>(eLoc.getOutArcs());
					ArrayList<Arc> metaOutArcs = eLoc.accessMetaOutArcs();
					tmp_outgoingArcs.addAll(metaOutArcs);
					//int arcsNumber = tmp_outgoingArcs.size();
					for (Arc arc : tmp_outgoingArcs) { //wszystkie łuki wyjściowe
						String arcType = "" + arc.getArcType();
						if(arc.arcXTPNbox.isXTPN())
							arcType = "XTPN";
						arcType += directedSuffix(arc);

						Node endNode = arc.getEndNode();
						if (endNode instanceof Place) {
							String startLoc = "T" + t + "(" + e + ")";
							Place endPlace = (Place) endNode;
							int endNodeIndex = places.indexOf(endPlace);
							ElementLocation endNodeLocation = arc.getEndLocation();
							int endNodeLocationIndex = -1;
							for (int e2 = 0; e2 < endPlace.getElementLocations().size(); e2++) {
								if (endNodeLocation == endPlace.getElementLocations().get(e2)) {
									endNodeLocationIndex = e2;
									break;
								}
							}

							String endLoc = "P" + endNodeIndex + "(" + endNodeLocationIndex + ")";
							int weight = arc.getWeight();

							StringBuilder brokenLine = new StringBuilder();
							if (!arc.accessBreaks().isEmpty()) {
								brokenLine.append(";");
								for (Point point : arc.accessBreaks()) {
									brokenLine.append(point.x);
									brokenLine.append("-");
									brokenLine.append(point.y);
									brokenLine.append("x");
								}
								brokenLine = new StringBuilder(brokenLine.substring(0, brokenLine.length() - 1));
							} else {
								brokenLine.append(";99999-11111");
							}

							boolean isColored = arc.getArcType() == TypeOfArc.COLOR;

							String coloredWeights = arc.getColorWeight(0) + ":" + arc.getColorWeight(1) + ":" + arc.getColorWeight(2) + ":"
									+ arc.getColorWeight(3) + ":" + arc.getColorWeight(4) + ":" + arc.getColorWeight(5);

							if(isColored) {
								bw.write(spaces(sp) + "<Arc: " + arcType + "; " + startLoc + " -> " + endLoc + "; " + weight + ">" + brokenLine + ";" + isColored
										+ ";" + coloredWeights + newline);
							} else {
								bw.write(spaces(sp) + "<Arc: " + arcType + "; " + startLoc + " -> " + endLoc + "; " + weight + ">" + brokenLine + newline);
							}

							savedArcs++;
						} else if (endNode instanceof MetaNode) {
							String startLoc = "T" + t + "(" + e + ")";
							MetaNode endMetanode = (MetaNode) endNode;
							int endNodeIndex = metaNodes.indexOf(endMetanode);
							ElementLocation endNodeLocation = arc.getEndLocation();
							int endNodeLocationIndex = -1;
							for (int e2 = 0; e2 < endMetanode.getElementLocations().size(); e2++) {
								if (endNodeLocation == endMetanode.getElementLocations().get(e2)) {
									endNodeLocationIndex = e2;
									break;
								}
							}
							String endLoc = "M" + endNodeIndex + "(" + endNodeLocationIndex + ")";
							int weight = arc.getWeight();

							bw.write(spaces(sp) + "<Arc: " + arcType + "; " + startLoc + " -> " + endLoc + "; " + weight + ">" + newline);
							savedArcs++;
						}
					}
				}
			}

			for(int m=0; m<metaNumber; m++) {
				MetaNode metaNode = metaNodes.get(m);
				int elLocations = metaNode.getElementLocations().size();
				for(int e=0; e<elLocations; e++) { //wszystkie lokalizacje meta-węzła
					ElementLocation eLoc = metaNode.getElementLocations().get(e);
					ArrayList<Arc> tmp_outgoingArcs = new ArrayList<>(eLoc.getOutArcs());
					ArrayList<Arc> metaOutArcs = eLoc.accessMetaOutArcs();
					tmp_outgoingArcs.addAll(metaOutArcs);

					for (Arc arc : tmp_outgoingArcs) { //wszystkie łuki wyjściowe
						String arcType = "" + arc.getArcType();
						Node endNode = arc.getEndNode();
						if (endNode instanceof Place) {
							String startLoc = "M" + m + "(" + e + ")";
							Place endPlace = (Place) endNode;
							int endNodeIndex = places.indexOf(endPlace);
							ElementLocation endNodeLocation = arc.getEndLocation();
							int endNodeLocationIndex = -1;
							for (int e2 = 0; e2 < endPlace.getElementLocations().size(); e2++) {
								if (endNodeLocation == endPlace.getElementLocations().get(e2)) {
									endNodeLocationIndex = e2;
									break;
								}
							}

							String endLoc = "P" + endNodeIndex + "(" + endNodeLocationIndex + ")";
							int weight = arc.getWeight();

							bw.write(spaces(sp) + "<Arc: " + arcType + "; " + startLoc + " -> " + endLoc + "; " + weight + ">" + newline);
							savedArcs++;
						} else if (endNode instanceof Transition) {
							String startLoc = "M" + m + "(" + e + ")";
							Transition endTransition = (Transition) endNode;
							int endNodeIndex = transitions.indexOf(endTransition);
							ElementLocation endNodeLocation = arc.getEndLocation();
							int endNodeLocationIndex = -1;
							for (int e2 = 0; e2 < endTransition.getElementLocations().size(); e2++) {
								if (endNodeLocation == endTransition.getElementLocations().get(e2)) {
									endNodeLocationIndex = e2;
									break;
								}
							}

							String endLoc = "T" + endNodeIndex + "(" + endNodeLocationIndex + ")";
							int weight = arc.getWeight();

							bw.write(spaces(sp) + "<Arc: " + arcType + "; " + startLoc + " -> " + endLoc + "; " + weight + ">" + newline);
							savedArcs++;
						}
					}
				}
			}
			sp = 2;
			
			bw.write(spaces(sp)+"<Arcs data block end"+">"+newline);
			
			ArrayList<Integer> arcClasses = Check.getArcClassCount();
			int readArcs = arcClasses.get(1) / 2;
			int doubleArc = arcClasses.get(5) / 2;
			int totalArcs = arcs.size();
			if(savedArcs != totalArcs) {
				overlord.log(lang.getText("LOGentry00231a")+" "
						+savedArcs+" "+lang.getText("LOGentry00231b")+ " "+totalArcs+" "+lang.getText("LOGentry00231c"), "error", true);
				return false;
			}
			
			bw.write(spaces(sp)+"<Functions data block"+">"+newline);
			sp = 4;
			for(int t=0; t<transitions.size(); t++) {
				Transition transition = transitions.get(t);
				ArrayList<FunctionContainer> fVector = transition.fpnExtension.accessFunctionsList();
				for(FunctionContainer fc : fVector) {
					if(fc.simpleExpression.isEmpty())
						continue;
					
                    if (fc.arc == null || !arcs.contains(fc.arc)) continue;
                    boolean incoming = fc.arc.getEndNode() == transition;
                    int p = places.indexOf(incoming ? fc.arc.getStartNode() : fc.arc.getEndNode());
                    if (p < 0 || (!incoming && fc.arc.getStartNode() != transition))
                        throw new IOException("Invalid functional arc at t" + t);
                    // The cached fID can still contain the index from before a place was removed.
                    String id = incoming ? "p" + p + "-->T" : "T-->p" + p;
                    bw.write(spaces(sp) + "<T" + t + ";" + id + ";" + fc.simpleExpression
                            + ";" + fc.correct + ";" + fc.enabled + ">" + newline);
				}
			}
			
			sp = 2;
			bw.write(spaces(sp)+"<Functions data block end"+">"+newline);

			return true;
		} catch (Exception e) {
			overlord.log(lang.getText("LOGentry00232exception")+"\n"+e.getMessage(), "error", true);
			return false;
		}
	}
	
	/**
	 * Metoda służąca do zapisania w pliku projektu t-inwariantów (CSV) oraz ich nazw.
	 * @param bw (<b>BufferedWriter</b>) obiekt zapisujący.
	 * @return (<b>boolean</b>) - true, jeśli wszystko się udało.
	 */
	private boolean saveT_Invariants(BufferedWriter bw) {
		try {
			if(t_invariantsMatrix == null) {
				bw.write(spaces(2)+"<Invariants: 0>"+newline);
				bw.write(spaces(2)+"<EOI>"+newline);
				return true; // Poprawnie zapisany pusty blok.
			}
			
			int sp = 2;
			int invNumber = t_invariantsMatrix.size();
			
			if(invNumber == 0) {
				bw.write(spaces(2)+"<Invariants: 0>"+newline);
				bw.write(spaces(2)+"<EOI>"+newline);
				return true; // Poprawnie zapisany pusty blok.
			}
	
			bw.write(spaces(sp)+"<Invariants: "+invNumber+">"+newline);
			int invSize = t_invariantsMatrix.get(0).size();
			for(int i=0; i<invNumber; i++) {
				sp = 4;
				ArrayList<Integer> invariant = t_invariantsMatrix.get(i);
				StringBuilder line = new StringBuilder(i + ";");
				
				for(int it=0; it<invSize; it++) {
					line.append(invariant.get(it)).append(";");
				}
				line = new StringBuilder(line.substring(0, line.length() - 1)); //usun ostatni ';'
				bw.write(spaces(sp)+line+newline);
			}
			sp = 2;
			bw.write(spaces(sp)+"<EOI>"+newline);
			
			bw.write(spaces(sp)+"<Invariants names>"+newline);
			for(int i=0; i<invNumber; i++) {
				sp = 4;
				bw.write(spaces(sp)+Tools.convertToCode(t_invariantsNames.get(i))+newline);
			}
			bw.write(spaces(2)+"<EOIN>"+newline);
			return true;
		} catch (Exception e) {
			overlord.log(lang.getText("LOGentry00233exception")+"\n"+e.getMessage(), "error", true);
			return false;
		}
	}
	
	/**
	 * Metoda służąca do zapisania w pliku projektu p-inwariantów (CSV) oraz ich nazw.
	 * @param bw (<b>BufferedWriter</b>) obiekt zapisujący.
	 * @return (<b>boolean</b>) - true, jeśli wszystko się udało.
	 */
	private boolean saveP_Invariants(BufferedWriter bw) {
		try {
			if(p_invariantsMatrix == null) {
				bw.write(spaces(2)+"<PInvariants: 0>"+newline);
				bw.write(spaces(2)+"<EOPI>"+newline);
				return true; // Poprawnie zapisany pusty blok.
			}
			
			int sp = 2;
			int invNumber = p_invariantsMatrix.size();
			
			if(invNumber == 0) {
				bw.write(spaces(2)+"<PInvariants: 0>"+newline);
				bw.write(spaces(2)+"<EOPI>"+newline);
				return true; // Poprawnie zapisany pusty blok.
			}
	
			bw.write(spaces(sp)+"<PInvariants: "+invNumber+">"+newline);
			int invSize = p_invariantsMatrix.get(0).size();
			for(int i=0; i<invNumber; i++) {
				sp = 4;
				ArrayList<Integer> invariant = p_invariantsMatrix.get(i);
				StringBuilder line = new StringBuilder(i + ";");
				
				for(int it=0; it<invSize; it++) {
					line.append(invariant.get(it)).append(";");
				}
				line = new StringBuilder(line.substring(0, line.length() - 1)); //usun ostatni ';'
				bw.write(spaces(sp)+line+newline);
			}
			sp = 2;
			bw.write(spaces(sp)+"<EOPI>"+newline);
			
			bw.write(spaces(sp)+"<PInvariants names>"+newline);
			for(int i=0; i<invNumber; i++) {
				sp = 4;
				bw.write(spaces(sp)+Tools.convertToCode(p_invariantsNames.get(i))+newline);
			}
			bw.write(spaces(2)+"<EOPIN>"+newline);
			
			return true;
		} catch (Exception e) {
			overlord.log(lang.getText("LOGentry00234exception")+"\n"+e.getMessage(), "error", true);
			return false;
		}
	}
	
	/**
	 * Metoda służąca do zapisania w pliku projektu zbiorów MCT oraz ich nazw.
	 * @param bw BufferedWriter - obiekt zapisujący
	 * @return boolean - true, jeśli wszystko dobrze poszło
	 */
	private boolean saveMCT(BufferedWriter bw) {
		try {
			if(mctData == null) {
				bw.write(spaces(2)+"<MCT: 0>"+newline);
				bw.write(spaces(2)+"<EOM>"+newline);
				return true; // Poprawnie zapisany pusty blok.
			}
			
			int sp = 2;
			int mctNumber = mctData.size();
			
			if(mctNumber == 0) {
				bw.write(spaces(2)+"<MCT: 0>"+newline);
				bw.write(spaces(2)+"<EOM>"+newline);
				return true; // Poprawnie zapisany pusty blok.
			}
	
			bw.write(spaces(sp)+"<MCT: "+mctNumber+">"+newline);
			for (ArrayList<Transition> mctDatum : mctData) {
				sp = 4;
				if (mctDatum.isEmpty()) {
					bw.write(";" + newline);
					continue;
				}

				StringBuilder mctLine = new StringBuilder();
				for (Transition trans : mctDatum) {
					mctLine.append(transitions.indexOf(trans)).append(";");
				}
				mctLine = new StringBuilder(mctLine.substring(0, mctLine.length() - 1)); //usun ostatni ';'
				bw.write(spaces(sp) + mctLine + newline);
			}
			sp = 2;
			bw.write(spaces(sp)+"<EOM>"+newline);
			bw.write(spaces(sp)+"<MCT names>"+newline);
			for(int i=0; i<mctNumber; i++) {
				sp = 4;
				bw.write(spaces(sp)+Tools.convertToCode(mctNames.get(i))+newline);
			}
			sp = 2;
			bw.write(spaces(sp)+"<EOMn>"+newline);
			
			return true;
		} catch (Exception e) {
			overlord.log(lang.getText("LOGentry00235exception")+"\n"+e.getMessage(), "error", true);
			return false;
		}
	}
	
	/**
	 * Metoda zapisuje tablicę wektorów firing rates tranzycji.
	 * @param bw (<b>BufferedWriter</b>) obiekt zapisujący.
	 * @return (<b>boolean</b>) - true, jeśli wszystko się udało.
	 */
	private boolean saveFiringRates(BufferedWriter bw) {
		try {
			int sp = 2;
			int frNumber = firingRatesMatrix.size();
	
			if(!transitions.isEmpty()) {
				bw.write(spaces(sp)+"<FRvectors: "+frNumber+">"+newline);
				for (SPNdataVector ratesMatrix : firingRatesMatrix) {
					sp = 4;
					StringBuilder dataLine = new StringBuilder("version101:");
					for (SPNtransitionData frc : ratesMatrix.accessVector()) {
						dataLine.append(frc.returnSaveVector()).append(";");
					}
					dataLine = new StringBuilder(dataLine.substring(0, dataLine.length() - 1)); //usun ostatni ';'
					bw.write(spaces(sp) + dataLine + newline);

					bw.write(spaces(sp) + ratesMatrix.getSPNtype() + ";" + newline);
					bw.write(spaces(sp) + Tools.convertToCode(ratesMatrix.getDescription()) + newline);
				}
			} else {
				bw.write(spaces(sp)+"<FRvectors: 0>"+newline);
			}
			sp = 2;
			bw.write(spaces(sp)+"<EOFRv>"+newline);		
			return true;
		} catch (Exception e) {
			overlord.log(lang.getText("LOGentry00239exception")+"\n"+e.getMessage(), "error", true);
			return false;
		}
	}
	
	/**
	 * Sekcja odpowiedzialna za zapis tablicy wektorów danych SSA.
	 * @param bw (<b>BufferedWriter</b>) obiekt zapisujący.
	 * @return (<b>boolean</b>) - true, jeśli wszystko się udało.
	 */
	private boolean saveSSAvectors(BufferedWriter bw) {
		try {
			int sp = 2;
			int ssaNumber = ssaMatrix.size();
	
			if(!places.isEmpty()) {
				bw.write(spaces(sp)+"<SSA vectors: "+ssaNumber+">"+newline);
				for (SSAplacesVector matrix : ssaMatrix) {
					sp = 4;
					StringBuilder stateLine = new StringBuilder();
					for (Double value : matrix.accessVector()) {
						stateLine.append(value).append(";");
					}
					stateLine = new StringBuilder(stateLine.substring(0, stateLine.length() - 1)); //usun ostatni ';'
					bw.write(spaces(sp) + stateLine + newline);

					String ssaType = matrix.getType().toString();
					double ssaVolume = matrix.getVolume();
					bw.write(spaces(sp) + ssaType + ";" + ssaVolume + newline);
					bw.write(spaces(sp) + Tools.convertToCode(matrix.getDescription()) + newline);
				}
			} else {
				bw.write(spaces(sp)+"<SSA vectors: 0>"+newline);
			}
			
			sp = 2;
			bw.write(spaces(sp)+"<EOSSA>"+newline);
			return true;
		} catch (Exception e) {
			overlord.log(lang.getText("LOGentry00240exception")+"\n"+e.getMessage(), "error", true);
			return false;
		}
	}
	
	/**
	 * Metoda zwraca łańcuch znaków o zadanej liczbie spacji.
	 * @param howMany (<b>int</b>) ile spacji.
	 * @return (<b>String</b>) - łańcuch spacji.
	 */
	private String spaces(int howMany) {
		return " ".repeat(Math.max(0, howMany));
	}
}
