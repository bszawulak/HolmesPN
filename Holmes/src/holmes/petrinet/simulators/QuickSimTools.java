package holmes.petrinet.simulators;

import holmes.utilities.DiagnosticLog;
import java.awt.Color;
import java.util.ArrayList;
import java.util.concurrent.atomic.AtomicBoolean;
import javax.swing.AbstractButton;
import javax.swing.SwingUtilities;
import holmes.darkgui.StateAccess;

import javax.swing.JOptionPane;
import javax.swing.JProgressBar;

import holmes.darkgui.GUIManager;
import holmes.darkgui.LanguageManager;
import holmes.darkgui.dockwindows.HolmesDockWindowsTable;
import holmes.darkgui.holmesInterface.HolmesRoundedButton;
import holmes.petrinet.data.P_StateManager;
import holmes.petrinet.data.PetriNet;
import holmes.petrinet.data.StatePlacesVector;
import holmes.petrinet.elements.*;
import holmes.petrinet.simulators.xtpn.StateSimDataContainer;
import holmes.petrinet.simulators.xtpn.StateSimulatorXTPN;
import holmes.utilities.Tools;
import holmes.windows.HolmesNotepad;
import holmes.windows.managers.HolmesStatesManager;

/**
 * Nakładka na symulator stanów odpowiedzialna za wyświetlanie informacji statystycznych na obrazie sieci.
 */
public class QuickSimTools {
	private static final GUIManager overlord = GUIManager.getDefaultGUIManager();
	private static final LanguageManager lang = GUIManager.getLanguageManager();
	private StateSimulator stateSimulatorPN;
	private StateSimulatorXTPN stateSimulatorXTPN;
	private boolean scanTransitions = true;
	private boolean scanPlaces = true;
	private boolean markArcs = true;

	private static final AtomicBoolean running = new AtomicBoolean();
	private AbstractButton startButton, stopButton;
	private JProgressBar progress;
	private volatile boolean cancelled;
	private Runnable publication;
	private boolean maxMode;
	private String input;
	private StartMarking marking;
	private StatePlacesVector resultRow;
	private PetriNet project;
	private long started;
	private static long nextRun;

	public QuickSimTools(HolmesDockWindowsTable panel) { }

	/** The displayed index is one-based. Compare logical places, never their portals. */
	public record StartMarking(int number, int differences) {
		private static final int INVALID = -1, EMPTY = -2;

		public static StartMarking read(PetriNet net) {
			var manager = net.accessStatesManager();
			int index = manager.selectedStatePN;
			var row = manager.getStatePN(index);
			if (row == null) return new StartMarking(0, INVALID);
			int placeIndex = 0, differences = 0;
			// This is also used by the visible tab's timer. Avoid copying all places on each tick.
			for (Node node : net.getNodes()) {
				if (!(node instanceof Place place)) continue;
				if (placeIndex >= row.getSize()) return new StartMarking(index + 1, INVALID);
				Double count = row.accessVector().get(placeIndex++);
				if (count == null || !P_StateManager.validCount(count))
					return new StartMarking(index + 1, INVALID);
				if (count.intValue() != place.getTokensNumber()) differences++;
			}
			if (placeIndex != row.getSize()) return new StartMarking(index + 1, INVALID);
			return new StartMarking(index + 1, placeIndex == 0 ? EMPTY : differences);
		}

		public String sourceText() {
			return number == 0 ? lang.getText("SM6_qOpen") : lang.getText("SM6_qStart").formatted(number);
		}

		public String drawingText() {
			return switch (differences) {
				case EMPTY -> lang.getText("SM35_noPlaces");
				case INVALID -> lang.getText("SM6_qInvalid");
				case 0 -> lang.getText("SM6_qSame").formatted(number);
				case 1 -> lang.getText("SM6_qOne").formatted(number);
				default -> lang.getText("SM6_qOther").formatted(number, differences);
			};
		}
	}

	public static boolean isRunning() { return running.get(); }

	/** Reopening a project reuses the same PetriNet, but replaces its rows. */
	public void clearStaleResult(PetriNet net, JProgressBar bar) {
		if (resultRow == null || progress != null) return;
		if (net.getProjectType() == PetriNet.GlobalNetType.XTPN ||
				net.accessStatesManager().getStatePN(marking.number() - 1) != resultRow) {
			resultRow = null;
			bar.setValue(0);
			bar.setString(null);
			bar.setToolTipText(null);
		}
	}

	public void bind(AbstractButton start, AbstractButton stop) {
		startButton = start;
		stopButton = stop;
		stopButton.setEnabled(false);
		stopButton.addActionListener(event -> requestStop());
	}

	public void requestStop() {
		if (progress == null) return;
		cancelled = true;
		if (stopButton != null) stopButton.setEnabled(false);
		progress.setString(lang.getText("SM4_stopping"));
		if (stateSimulatorPN != null) stateSimulatorPN.setCancelStatus(true);
		if (stateSimulatorXTPN != null) stateSimulatorXTPN.setCancelStatus(true);
	}

	private void warn(String key, JProgressBar bar) {
		JOptionPane.showMessageDialog(bar, lang.getText(key), lang.getText("problem"), JOptionPane.INFORMATION_MESSAGE);
	}

	private boolean allowed(boolean xtpn, JProgressBar bar) {
		PetriNet net = overlord.getWorkspace().getProject();
		if (!net.acceptsSimulatorFamily(xtpn)) {
			warn(xtpn ? "HSMwin_entry004" : "SM4_useFast", bar);
			return false;
		}
		if (!StateAccess.allow(net, xtpn, bar)) return false;
		project = net;
		return true;
	}

	/** Rezerwacja aż do zakończenia publikacji na EDT. Stop jedynie zgłasza żądanie. */
	private void launch(Runnable task, JProgressBar bar) {
		if (!running.compareAndSet(false, true)) return;
		publication = null;
		progress = bar;
		cancelled = false;
		started = ++nextRun;
		bar.setMaximum(100);
		bar.setValue(0);
		bar.setString(null);
		bar.setToolTipText(input);
		if (startButton != null) startButton.setEnabled(false);
		if (stopButton != null) stopButton.setEnabled(true);
		project.setSimulationActive(true);
		// Log once across the worker and the EDT, including a late Stop before publication.
		var run = task == stateSimulatorPN ? stateSimulatorPN.startDiagnostics()
				: stateSimulatorXTPN.startDiagnostics();
		try {
			new Thread(() -> {
				Throwable problem = null;
				try {
					task.run();
				} catch (RuntimeException | Error failure) {
					problem = failure;
				} finally {
					Throwable result = problem;
					SwingUtilities.invokeLater(() -> finish(result, run, task));
				}
			}, "Holmes-QuickSim-" + started).start();
		} catch (RuntimeException | Error error) {
			finish(error, run, task);
		}
	}

	private void finish(Throwable failure, DiagnosticLog.Operation run, Runnable task) {
		JProgressBar bar = progress;
		String notice = null;
		try {
			if (failure != null) {
				run.fail(failure);
				overlord.log(failure.toString(), "error", true);
				progress.setString(lang.getText("error"));
			} else if (cancelled || overlord.getWorkspace().getProject() != project) {
				if (task == stateSimulatorPN) stateSimulatorPN.finishDiagnostics(run, true);
				else stateSimulatorXTPN.finishDiagnostics(run, true);
				progress.setString(lang.getText("SM4_stopped"));
			} else if (stateSimulatorPN != null && stateSimulatorPN.quickDeadlock() != null
					&& stateSimulatorPN.quickDeadlock().lastStep() == 0) {
				stateSimulatorPN.finishDiagnostics(run, false);
				progress.setString(lang.getText("SM6_qDeadStart").formatted(marking.number()));
				notice = lang.getText("SM6_qDead") + "\n\n" + marking.sourceText() + "\n" + marking.drawingText();
			} else if (publication == null) {
				run.fail("reason=no_data");
				progress.setString(lang.getText("SM4_noSteps"));
			} else {
				progress.setValue(100);
				publication.run();
				if (task == stateSimulatorPN) stateSimulatorPN.finishDiagnostics(run, false);
				else stateSimulatorXTPN.finishDiagnostics(run, false);
			}
		} catch (RuntimeException error) {
			run.fail(error);
			progress.setString(lang.getText("error"));
			overlord.log(error.toString(), "error", true);
		} catch (Error error) {
			run.fail(error);
			throw error;
		} finally {
			project.setSimulationActive(false);
			progress = null;
			publication = null;
			stateSimulatorPN = null;
			stateSimulatorXTPN = null;
			running.set(false);
			if (startButton != null) startButton.setEnabled(true);
			if (stopButton != null) stopButton.setEnabled(false);
		}
		// Unlock first: a modal dialog can open the manager immediately.
		if (notice != null && !java.awt.GraphicsEnvironment.isHeadless()) {
			Object[] options = {lang.getText("SM6_qOpen"), javax.swing.UIManager.getString("OptionPane.okButtonText")};
			int answer = JOptionPane.showOptionDialog(bar, notice, lang.getText("SM6_qDeadTitle"),
					JOptionPane.DEFAULT_OPTION, JOptionPane.INFORMATION_MESSAGE, null, options, options[1]);
			if (answer == 0 && project == overlord.getWorkspace().getProject() && project.acceptsSimulatorFamily(false))
				HolmesStatesManager.open(SwingUtilities.getWindowAncestor(bar));
		}
	}

	public void acquireData(boolean scanTransitions, boolean scanPlaces, boolean markArcs, boolean repetitions, JProgressBar bar) {
		if (!allowed(false, bar)) return;
		this.scanTransitions = scanTransitions;
		this.scanPlaces = scanPlaces;
		this.markArcs = markArcs;
		var options = overlord.simSettings;
		if (options.getSimSteps() <= 0 || (repetitions && options.getRepetitions() <= 0)) {
			warn("SM4_limit", bar);
			return;
		}
		stateSimulatorPN = new StateSimulator();
		if (!stateSimulatorPN.initiateSim(true, null)) {
			warn("HSKAwin_entry003", bar);
			return;
		}
		maxMode = options.isMaxMode();
		marking = StartMarking.read(project);
		resultRow = project.accessStatesManager().getStatePN(stateSimulatorPN.sourceRow());
		input = marking.sourceText() + "   ·   " + options.getSimSteps()
				+ " × " + (repetitions ? options.getRepetitions() : 1);
		stateSimulatorPN.setThreadDetails(repetitions ? 5 : 6, bar, this);
		overlord.simSettings.quickSimToken = false;
		project.repaintAllGraphPanels();
		launch(stateSimulatorPN, bar);
	}


	public void acquireDataXTPN(boolean bySteps, int steps, double time, boolean repeate, int repetitions
			, boolean knockout, JProgressBar quickProgressBar, HolmesRoundedButton button) {
		if (!allowed(true, quickProgressBar)) return;
		if ((bySteps ? steps <= 0 : !Double.isFinite(time) || time <= 0) || (repeate && repetitions <= 0)) {
			warn("SM4_limit", quickProgressBar);
			return;
		}
		startButton = button;
		boolean isKnockout = false;
		if(knockout) {
			if(repeate) {
				for(Transition trans : overlord.getWorkspace().getProject().getTransitions()) {
					if(trans.isKnockedOut()) {
						isKnockout = true;
						break;
					}
				}

				if(!isKnockout) {
					JOptionPane.showMessageDialog(null, lang.getText("QST_entry003")
							, lang.getText("QST_entry003t"), JOptionPane.INFORMATION_MESSAGE);
					return;
				}
			} else {
				JOptionPane.showMessageDialog(null, lang.getText("QST_entry004")
						, lang.getText("QST_entry004t"), JOptionPane.INFORMATION_MESSAGE);
				return;
			}
		}

		var options = overlord.simSettings.copy();
		options.setNetType(SimulatorGlobals.SimNetType.XTPN, true);
		options.setSimSteps_XTPN(steps);
		options.setSimTime_XTPN(time);
		options.setTimeSimulationStatus_XTPN(!bySteps);
		options.setSimRepetitions_XTPN(repeate ? repetitions : 1);
		stateSimulatorXTPN = new StateSimulatorXTPN();
		if (!stateSimulatorXTPN.initiateSim(options)) {
			warn("HSKAwin_entry003", quickProgressBar);
			return;
		}
		input = lang.getText("SM4_drawing") + "   ·   " + (bySteps ? Integer.toString(steps) : "τ " + time)
				+ " × " + options.getSimRepetitions_XTPN();
		stateSimulatorXTPN.setThreadDetails(knockout ? 3 : repeate ? 2 : 1, this, options, quickProgressBar, button);
		launch(stateSimulatorXTPN, quickProgressBar);
	}

	/**
	 * Metoda wywoływana przez wątek symulacji qSim gdy zakończy główną symulację sieci. Przekazywane są
	 * do niej, poza oczywiście wektorami miejsc i tranzycji, dane zebrane w symulacji, w liście quickSimAllStats.
	 * @param quickSimAllStats (<b>ArrayList[ArrayList[Double]]</b>) wektory danych z symulacji.
	 * @param transitions (<b>ArrayList[Transition]</b>) wektor tranzycji.
	 * @param places (<b>ArrayList[Place]</b>) wektor miejsc.
	 */
	public void finishedStatsData(ArrayList<ArrayList<Double>> quickSimAllStats, ArrayList<Transition> transitions,
			ArrayList<Place> places) {
		if (quickSimAllStats == null) return;
		publication = () -> drawStats(quickSimAllStats, transitions, places);
	}

	private void drawStats(ArrayList<ArrayList<Double>> quickSimAllStats, ArrayList<Transition> transitions, ArrayList<Place> places) {
		if (!project.getTransitions().equals(transitions) || !project.getPlaces().equals(places)) {
			progress.setString(lang.getText("SM4_changed"));
			return;
		}
		ArrayList<Double> avgFire = quickSimAllStats.get(0);
		ArrayList<Double> avgTokens = quickSimAllStats.get(2);
		
		overlord.simSettings.quickSimToken = true;
		int transSize = transitions.size();
		int placesSize = places.size();
		
		double max = 0;
		for(int t=0; t<transSize; t++) {
			if(avgFire.get(t) > max)
				max = avgFire.get(t);
		}
		if(maxMode)
			max = 1;

		for(int t=0; t<transSize; t++) {
			Transition trans = transitions.get(t);
			double firing = avgFire.get(t);
			trans.qSimBoxT.qSimFired = firing;

			trans.drawGraphBoxT.setAddText(Tools.cutValueExt(firing, 8));
			
			double reliance = max > 0 ? firing / max : 0;

			trans.qSimBoxT.qSimFillValue = (int)((double)30 * reliance);
			
			if(firing < 0.05) {
				trans.qSimBoxT.qSimFillColor = Color.RED;
				trans.qSimBoxT.qSimFillValue = 5;
			} else if(firing < 0.15) {
				trans.qSimBoxT.qSimFillColor = Color.ORANGE;
			} else { 
				trans.qSimBoxT.qSimFillColor = Color.GREEN;
			}
			
			if(scanTransitions) {
				for(ElementLocation el : trans.getElementLocations()) {
					el.qSimDrawed = true;
				}
				
				trans.qSimBoxT.qSimDrawed = true;
				trans.qSimBoxT.qSimDrawStats = true;
				if(firing < 0.01) {
					trans.qSimArcSign = true;
					trans.qSimBoxT.qSimOvalColor = Color.RED;
				} else {
					trans.qSimArcSign = false;
				}
			} else {
				for (ElementLocation el : trans.getElementLocations()) el.qSimDrawed = false;
                trans.qSimBoxT.qSimDrawed = false;
				trans.qSimBoxT.qSimDrawStats = false;
				trans.qSimArcSign = false;
			}
		}
		double maxT = 0;
		for(int p=0; p<placesSize; p++) {
			if(avgTokens.get(p) > maxT)
				maxT = avgTokens.get(p);
		}
		
		for(int p=0; p<placesSize; p++) {
			Place place = places.get(p);
			double avgT = avgTokens.get(p);
			
			place.qSimBoxP.qSimTokens = avgT;
			if(avgT == 0) {
				place.qSimBoxP.qSimFillValue = 0;
                place.qSimBoxP.qSimFillColor = Color.BLACK;
				place.qSimBoxP.qSimOvalColor = Color.RED;
			} else if(avgT < 1){
				place.qSimBoxP.qSimFillColor = Color.RED;
				place.qSimBoxP.qSimFillValue = 4;
			} else if(avgT < 5){
				place.qSimBoxP.qSimFillColor = Color.ORANGE;
				place.qSimBoxP.qSimFillValue = 8;
			} else {
				double reliance = avgT/maxT;
				int fill = (int)((double)30 * reliance);
				if(fill<8)
					fill = 8;
				place.qSimBoxP.qSimFillValue = fill;
				place.qSimBoxP.qSimFillColor = Color.GREEN;
			}
			
			if(scanPlaces) {
				place.qSimBoxP.qSimDrawed = true;
				place.qSimBoxP.qSimDrawStats = true;

				for(ElementLocation el : place.getElementLocations()) {
					el.qSimDrawed = true;
				}
				place.qSimArcSign = ( avgT == 0 );
			} else {
				for (ElementLocation el : place.getElementLocations()) el.qSimDrawed = false;
                place.qSimBoxP.qSimDrawed = false;
				place.qSimBoxP.qSimDrawStats = false;
				place.qSimArcSign = false;
			}
		}
		ArrayList<Arc> arcs = overlord.getWorkspace().getProject().getArcs();
		for(Arc arc : arcs) {
			if(arc.getStartNode().qSimArcSign && arc.getEndNode().qSimArcSign) {
				arc.arcQSimBox.qSimForcedArc = true;
				arc.arcQSimBox.qSimForcedColor = Color.RED;
			} else {
				arc.arcQSimBox.qSimForcedArc = false;
				arc.arcQSimBox.qSimForcedColor = Color.BLACK;
			}
			if(!markArcs) {
				arc.arcQSimBox.qSimForcedArc = false;
				arc.arcQSimBox.qSimForcedColor = Color.BLACK;
			}
		}
		overlord.getWorkspace().getProject().repaintAllGraphPanels();
		// Preserve the run's source even if the user picks a different row for the next run.
		var deadlock = stateSimulatorPN.quickDeadlock();
		int number = marking.number();
		if (deadlock == null)
			progress.setString(lang.getText("SM6_qResult").formatted(number));
		else if (deadlock.repetitions() > 1)
			progress.setString(lang.getText("SM6_qDeadReps").formatted(number, deadlock.count(), deadlock.repetitions()));
		else if (deadlock.lastStep() == 1)
			progress.setString(lang.getText("SM6_qDeadOne").formatted(number));
		else
			progress.setString(lang.getText("SM6_qDeadAfter").formatted(number, deadlock.lastStep()));
	}

	/**
	 * Metoda wywoływana przez wątek symulacji qSimXTPN gdy zakończy główną symulację sieci. Przekazywane są
	 * do niej, poza oczywiście wektorami miejsc i tranzycji XTPN, dane zebrane w symulacji, w obiekcie
	 * klasy QuickSimMatrix.
	 * @param result (<b>StateSimulatorXTPN.QuickSimMatrix</b>) klasa kontener danych symulacju
	 * @param transitions (<b>ArrayList[TransitionXTPN]</b>) wektor tranzycji.
	 * @param places (<b>ArrayList[PlaceXTPN]</b>) wektor miejsc.
	 */
	public void finishedStatsDataXTPN(StateSimDataContainer result
			, ArrayList<TransitionXTPN> transitions, ArrayList<PlaceXTPN> places) {
		if (result != null)
			publication = () -> showXTPN(result, transitions, places);
	}

	private static double percent(double value, double total) {
		return total > 0 ? 100.0 * value / total : 0.0;
	}

	private void showXTPN(StateSimDataContainer result, ArrayList<TransitionXTPN> transitions, ArrayList<PlaceXTPN> places) {
		HolmesNotepad note = new HolmesNotepad(800, 600);
		note.addTextLineNL(input, "bold");
		if (result.simTime == 0 || result.simSteps == 0)
			note.addTextLineNL(lang.getText("SM4_noDuration"), "text");
		note.addTextLineNL(lang.getText("QST_entry005"), "text");
		note.addTextLineNL(lang.getText("QST_entry006")+"  " + Tools.cutValue(result.simSteps), "text");
		note.addTextLineNL(lang.getText("QST_entry007")+"   " + Tools.cutValue(result.simTime), "text");
		note.addTextLineNL(lang.getText("QST_entry008")+" " + (int)result.simReps, "text");

		long milisecond = result.compTime;
		long seconds = milisecond /= 1000;
		long hours = seconds / 3600;
		String h = hours+"";
		if(h.length() == 1)
			h = "0" + h;

		seconds = seconds - (hours * 3600);
		long minutes = seconds / 60;
		String m = minutes+"";
		if(m.length() == 1)
			m = "0" + m;

		seconds = seconds - (minutes * 60);
		String s = seconds+"";
		if(s.length() == 1)
			s = "0" + s;

		note.addTextLine(lang.getText("QST_entry009")+" ", "text");
		note.addTextLineNL(h + ":" + m + ":" + s, "text");

		int transIndex = 0;
		double simSteps = result.simSteps;
		double simTime = result.simTime;

		note.addTextLineNL("", "bold");
		note.addTextLineNL(lang.getText("QST_entry010"), "bold");
		for(TransitionXTPN trans : transitions) {

			double tmpSteps = result.transitionsStatistics.get(transIndex).get(0); //trans.simInactiveState
			double tmpTime = result.transitionsStatistics.get(transIndex).get(4); //trans.simInactiveTime

			
			note.addTextLine(lang.getText("QST_entry011")+" ", "text");
			note.addTextLine(""+transIndex, "bold");
			note.addTextLine( " ("+trans.getName()+")", "bold");
			note.addTextLine(" "+lang.getText("QST_entry012")+" ", "text");
			note.addTextLineNL(getTransType(trans), "bold");

			String strB = "err.";
			try {
				strB = String.format(lang.getText("QST_entry013"), (int)tmpSteps, Tools.cutValue(percent(tmpSteps, simSteps))
						, Tools.cutValue(tmpTime), Tools.cutValue(percent(tmpTime, simTime)));
			} catch (Exception e) {
				overlord.log(lang.getText("LOGentryLNGexc")+" "+"QST_entry013", "error", true);
			}
			//String text = "   "+"Inactive (#):"+"  "+(int)tmpSteps + " ("+Tools.cutValue(percent(tmpSteps, simSteps)) +
			//		"%) | \u03C4: "+ Tools.cutValue(tmpTime) + " ("+Tools.cutValue(percent(tmpTime, simTime))+"%)" ;
			note.addTextLineNL(strB, "text");

			tmpSteps = result.transitionsStatistics.get(transIndex).get(1); //trans.simActiveState
			tmpTime = result.transitionsStatistics.get(transIndex).get(5); //trans.simActiveTime
			strB = "err.";
			try {
				strB = String.format(lang.getText("QST_entry014"), (int)tmpSteps, Tools.cutValue(percent(tmpSteps, simSteps))
						, Tools.cutValue(tmpTime), Tools.cutValue(percent(tmpTime, simTime)));
			} catch (Exception e) {
				overlord.log(lang.getText("LOGentryLNGexc")+" "+"QST_entry014", "error", true);
			}
			
			//String text = "   Active (#):    "+(int)tmpSteps + " ("+Tools.cutValue(percent(tmpSteps, simSteps)) +
			//		"%) | \u03C4: "+ Tools.cutValue(tmpTime) + " ("+Tools.cutValue(percent(tmpTime, simTime))+"%)" ;
			note.addTextLineNL(strB, "text");

			tmpSteps = result.transitionsStatistics.get(transIndex).get(2); //trans.simProductionState
			tmpTime = result.transitionsStatistics.get(transIndex).get(6); //trans.simProductionTime
			strB = "err.";
			try {
				strB = String.format(lang.getText("QST_entry015"), (int)tmpSteps, Tools.cutValue(percent(tmpSteps, simSteps))
						, Tools.cutValue(tmpTime), Tools.cutValue(percent(tmpTime, simTime)));
			} catch (Exception e) {
				overlord.log(lang.getText("LOGentryLNGexc")+" "+"QST_entry015", "error", true);
			}
			
			//String text = "   Production (#): "+(int)tmpSteps + " ("+Tools.cutValue(percent(tmpSteps, simSteps)) +
			//		"%) | \u03C4: "+ Tools.cutValue(tmpTime) + " ("+Tools.cutValue(percent(tmpTime, simTime))+"%)" ;
			note.addTextLineNL(strB, "text");

			tmpSteps = result.transitionsStatistics.get(transIndex).get(3); //trans.simFiredState
			strB = "err.";
			try {
				strB = String.format(lang.getText("QST_entry016"), (int)tmpSteps);
			} catch (Exception e) {
				overlord.log(lang.getText("LOGentryLNGexc")+" "+"QST_entry016", "error", true);
			}
			
			//text = "   Fired (#): "+(int)tmpSteps ;
			note.addTextLineNL(strB, "text");

			note.addTextLineNL("", "text");
			transIndex++;
		}
		note.addTextLineNL("", "bold");
		note.addTextLineNL(lang.getText("QST_entry017"), "bold");
		int placeIndex = 0;
		for(PlaceXTPN place : places) {
			note.addTextLine(lang.getText("QST_entry018")+" ", "text");
			note.addTextLine(""+placeIndex, "bold");
			note.addTextLine( " ("+place.getName()+")", "bold");
			note.addTextLine(lang.getText("QST_entry019")+" ", "text");
			note.addTextLineNL(getPlaceType(place), "bold");

			double avgTokens = result.avgTokens.get(placeIndex);
			note.addTextLineNL(lang.getText("QST_entry020")+" "+Tools.cutValue(avgTokens), "text");
			placeIndex++;
		}

		note.setCaretFirstLine();
		note.setVisible(true);
	}


	/**
	 * Metoda wywoływana przez wątek symulacji qSimXTPN gdy zakończy główną symulację sieci na potrzeby porównania
	 * zachowania się sieci kiedy nic nie jest wyłączone (reference set) z sytuacją gdy tranzycja/e jest wyłączona
	 * (knockout set).
	 * @param result (<b>ArrayList[QuickSimMatrix]</b>) dwa obiekty danych: reference set i knockout set
	 * @param transitions (<b>ArrayList[TransitionXTPN]</b>) wektor tranzycji.
	 * @param places (<b>ArrayList[PlaceXTPN]</b>) wektor miejsc.
	 */
	public void finishedStatsDataXTPN_Knockout(ArrayList<StateSimDataContainer> result
			, ArrayList<TransitionXTPN> transitions, ArrayList<PlaceXTPN> places) {
		if (result != null && result.size() == 2)
			publication = () -> showKnockout(result, transitions, places);
	}

	private void showKnockout(ArrayList<StateSimDataContainer> result, ArrayList<TransitionXTPN> transitions, ArrayList<PlaceXTPN> places) {
		HolmesNotepad note = new HolmesNotepad(800, 600);
		note.addTextLineNL(input, "bold");
		if (result.stream().anyMatch(run -> run.simTime == 0 || run.simSteps == 0))
			note.addTextLineNL(lang.getText("SM4_noDuration"), "text");
		note.addTextLineNL(lang.getText("QST_entry021"), "text"); //Simulation data
		note.addTextLineNL(lang.getText("QST_entry022")+" " + (int)result.get(0).simReps, "text"); //Repetitions:
		note.addTextLineNL(lang.getText("QST_entry023"), "bold"); // * Reference set:
		note.addTextLine(lang.getText("QST_entry024")+"  ", "text"); //	  Avg. steps:
		note.addTextLineNL(Tools.cutValue(result.get(0).simSteps), "bold");
		note.addTextLine(lang.getText("QST_entry025")+"   ", "text"); //	  Avg. time:
		note.addTextLineNL(Tools.cutValue(result.get(0).simTime), "bold");
		note.addTextLine(lang.getText("QST_entry026")+"        ", "text"); //	  Time:
		note.addTextLineNL(Tools.getTime(result.get(0).compTime), "text");

		note.addTextLineNL(lang.getText("QST_entry027"), "bold"); // * Knockout set:
		note.addTextLine(lang.getText("QST_entry028")+"  ", "text"); //	  Avg. steps:
		note.addTextLineNL(Tools.cutValue(result.get(1).simSteps), "bold");
		note.addTextLine(lang.getText("QST_entry029")+"   ", "text"); //	  Avg. time:
		note.addTextLineNL(Tools.cutValue(result.get(1).simTime), "bold");
		note.addTextLine(lang.getText("QST_entry030")+"        ", "text"); //	  Time:
		note.addTextLineNL(Tools.getTime(result.get(1).compTime), "text");

		int transIndex = 0;
		double simStepsRef = result.get(0).simSteps;
		double simTimeRef = result.get(0).simTime;
		double simStepsKnock = result.get(1).simSteps;
		double simTimeKnock = result.get(1).simTime;

		note.addTextLineNL("", "bold");
		note.addTextLineNL(lang.getText("QST_entry031"), "bold"); //Transitions data
		for(TransitionXTPN trans : transitions) {

			double tmpStepsRef = result.get(0).transitionsStatistics.get(transIndex).get(0); //trans.simInactiveState
			double tmpTimeRef = result.get(0).transitionsStatistics.get(transIndex).get(4); //trans.simInactiveTime
			double tmpStepsKnock = result.get(1).transitionsStatistics.get(transIndex).get(0); //trans.simInactiveState
			double tmpTimeKnock = result.get(1).transitionsStatistics.get(transIndex).get(4); //trans.simInactiveTime

			double tmpStepsPercentRef = percent(tmpStepsRef, simStepsRef);
			double tmpTimePercentRef = percent(tmpTimeRef, simTimeRef);
			double tmpStepsPercentKnock = percent(tmpStepsKnock, simStepsKnock);
			double tmpTimePercentKnock = percent(tmpTimeKnock, simTimeKnock);

			note.addTextLine(lang.getText("QST_entry032")+" ", "text"); //Transition
			note.addTextLine(""+transIndex, "bold");
			note.addTextLine( " ("+trans.getName()+")", "bold");
			note.addTextLine(lang.getText("QST_entry033")+" ", "text"); // Type:
			note.addTextLineNL(getTransType(trans), "bold");

			String strB = "err.";
			try {
				strB = String.format(lang.getText("QST_entry034"), (int)tmpStepsRef, Tools.cutValue(tmpStepsPercentRef)
						, Tools.cutValue(tmpTimeRef), Tools.cutValue(tmpTimePercentRef));
			} catch (Exception e) {
				overlord.log(lang.getText("LOGentryLNGexc")+" "+"QST_entry034", "error", true);
			}
			//String text = " R Inactive (#):  "+(int)tmpStepsRef + " ("+Tools.cutValue(tmpStepsPercentRef) +
			//		"%) | \u03C4: "+ Tools.cutValue(tmpTimeRef) + " ("+Tools.cutValue(tmpTimePercentRef)+"%)" ;
			note.addTextLineNL(strB, "text");
			strB = "err.";
			try {
				strB = String.format(lang.getText("QST_entry035"), (int)tmpStepsKnock, Tools.cutValue(tmpStepsPercentKnock)
						, Tools.cutValue(tmpTimeKnock), Tools.cutValue(tmpTimePercentKnock));
			} catch (Exception e) {
				overlord.log(lang.getText("LOGentryLNGexc")+" "+"QST_entry035", "error", true);
			}
			
			//String text = " K Inactive (#):  "+(int)tmpStepsKnock + " ("+Tools.cutValue(tmpStepsPercentKnock) +
			//		"%) | \u03C4: "+ Tools.cutValue(tmpTimeKnock) + " ("+Tools.cutValue(tmpTimePercentKnock)+"%)" ;
			note.addTextLineNL(strB, "text");

			double diffSteps = tmpStepsRef - tmpStepsKnock;
			String signS = "+";
			if(diffSteps > 0)
				signS = "-";

			double diffTime = tmpTimeRef - tmpTimeKnock;
			String signT = "+";
			if(diffTime > 0)
				signT = "-";

			strB = "err.";
			try {
                strB = String.format(lang.getText("QST_entry036")
						, signS, (int)(Math.abs(tmpStepsRef - tmpStepsKnock)), signS, Tools.cutValue(Math.abs(tmpStepsPercentRef - tmpStepsPercentKnock))
						, signT, Tools.cutValue(Math.abs(tmpTimeRef - tmpTimeKnock)), signT, Tools.cutValue(Math.abs(tmpTimePercentRef - tmpTimePercentKnock)));
			} catch (Exception e) {
				overlord.log(lang.getText("LOGentryLNGexc")+" "+"QST_entry036", "error", true);
			}
			String textDeltaInactive = strB;
			
			//String textDeltaInactive = "   \u0394Inact.:  "+signS+(int)(Math.abs(tmpStepsRef - tmpStepsKnock)) + " ("+signS+Tools.cutValue(Math.abs(tmpStepsPercentRef - tmpStepsPercentKnock)) +
			//		"%) | \u0394\u03C4: "+signT+ Tools.cutValue(Math.abs(tmpTimeRef - tmpTimeKnock)) + " ("+signT+Tools.cutValue(Math.abs(tmpTimePercentRef - tmpTimePercentKnock))+"%)" ;

			//note.addTextLineNL(text, "text");
			//text = " \u0394 Inactive (#):  "+(int)(Math.abs(tmpStepsRef - tmpStepsKnock)) + " ("+Tools.cutValue(Math.abs(tmpStepsPercentRef - tmpStepsPercentKnock)) +
			//		"%) | \u0394\u03C4: "+ Tools.cutValue(Math.abs(tmpTimeRef - tmpTimeKnock)) + " ("+Tools.cutValue(Math.abs(tmpTimePercentRef - tmpTimePercentKnock))+"%)" ;
			//note.addTextLineNL(text, "text");

			tmpStepsRef = result.get(0).transitionsStatistics.get(transIndex).get(1); //trans.simActiveState
			tmpTimeRef = result.get(0).transitionsStatistics.get(transIndex).get(5); //trans.simActiveTime
			tmpStepsKnock = result.get(1).transitionsStatistics.get(transIndex).get(1); //trans.simActiveState
			tmpTimeKnock = result.get(1).transitionsStatistics.get(transIndex).get(5); //trans.simActiveTime

			tmpStepsPercentRef = percent(tmpStepsRef, simStepsRef);
			tmpTimePercentRef = percent(tmpTimeRef, simTimeRef);
			tmpStepsPercentKnock = percent(tmpStepsKnock, simStepsKnock);
			tmpTimePercentKnock = percent(tmpTimeKnock, simTimeKnock);

			strB = "err.";
			try {
				strB = String.format(lang.getText("QST_entry037"), (int)tmpStepsRef, Tools.cutValue(tmpStepsPercentRef)
						, Tools.cutValue(tmpTimeRef), Tools.cutValue(tmpTimePercentRef));
			} catch (Exception e) {
				overlord.log(lang.getText("LOGentryLNGexc")+" "+"QST_entry037", "error", true);
			}
			
			//String text = " R Active (#):    "+(int)tmpStepsRef + " ("+Tools.cutValue(tmpStepsPercentRef) +
			//		"%) | \u03C4: "+ Tools.cutValue(tmpTimeRef) + " ("+Tools.cutValue(tmpTimePercentRef)+"%)" ;
			note.addTextLineNL(strB, "text");
			strB = "err.";
			try {
				strB = String.format(lang.getText("QST_entry038"), (int)tmpStepsKnock, Tools.cutValue(tmpStepsPercentKnock)
						, Tools.cutValue(tmpTimeKnock), Tools.cutValue(tmpTimePercentKnock));
			} catch (Exception e) {
				overlord.log(lang.getText("LOGentryLNGexc")+" "+"QST_entry038", "error", true);
			}
			
			//String text = " K Active (#):    "+(int)tmpStepsKnock + " ("+Tools.cutValue(tmpStepsPercentKnock) +
			//		"%) | \u03C4: "+ Tools.cutValue(tmpTimeKnock) + " ("+Tools.cutValue(tmpTimePercentKnock)+"%)" ;
			note.addTextLineNL(strB, "text");

			diffSteps = tmpStepsRef - tmpStepsKnock;
			signS = "+";
			if(diffSteps > 0)
				signS = "-";

			diffTime = tmpTimeRef - tmpTimeKnock;
			signT = "+";
			if(diffTime > 0)
				signT = "-";

			strB = "err.";
			try {
                strB = String.format("   \u0394Act.  :  %s%d (%s%s%%) | \u0394\u03C4: %s%s (%s%s%%)"
						, signS, (int)(Math.abs(tmpStepsRef - tmpStepsKnock)), signS, Tools.cutValue(Math.abs(tmpStepsPercentRef - tmpStepsPercentKnock))
						, signT, Tools.cutValue(Math.abs(tmpTimeRef - tmpTimeKnock)), signT, Tools.cutValue(Math.abs(tmpTimePercentRef - tmpTimePercentKnock)));
			} catch (Exception e) {
				overlord.log(lang.getText("in-code")+" "+"incode", "error", true);
			}
			String textDeltaActive = strB; 
			//String textDeltaActive = "   \u0394Act.  :  "+signS+(int)(Math.abs(tmpStepsRef - tmpStepsKnock)) + " ("+signS+Tools.cutValue(Math.abs(tmpStepsPercentRef - tmpStepsPercentKnock)) +
			//		"%) | \u0394\u03C4: "+signT+ Tools.cutValue(Math.abs(tmpTimeRef - tmpTimeKnock)) + " ("+signT+Tools.cutValue(Math.abs(tmpTimePercentRef - tmpTimePercentKnock))+"%)" ;

			//text = " \u0394 Active (#):    "+(int)(Math.abs(tmpStepsRef - tmpStepsKnock)) + " ("+Tools.cutValue(Math.abs(tmpStepsPercentRef - tmpStepsPercentKnock)) +
			//		"%) | \u0394\u03C4: "+ Tools.cutValue(Math.abs(tmpTimeRef - tmpTimeKnock)) + " ("+Tools.cutValue(Math.abs(tmpTimePercentRef - tmpTimePercentKnock))+"%)" ;
			//note.addTextLineNL(text, "text");

			tmpStepsRef = result.get(0).transitionsStatistics.get(transIndex).get(2); //trans.simProductionState
			tmpTimeRef = result.get(0).transitionsStatistics.get(transIndex).get(6); //trans.simProductionTime
			tmpStepsKnock = result.get(1).transitionsStatistics.get(transIndex).get(2); //trans.simProductionState
			tmpTimeKnock = result.get(1).transitionsStatistics.get(transIndex).get(6); //trans.simProductionTime

			tmpStepsPercentRef = percent(tmpStepsRef, simStepsRef);
			tmpTimePercentRef = percent(tmpTimeRef, simTimeRef);
			tmpStepsPercentKnock = percent(tmpStepsKnock, simStepsKnock);
			tmpTimePercentKnock = percent(tmpTimeKnock, simTimeKnock);

			strB = "err.";
			try {
				strB = String.format(lang.getText("QST_entry040")
						, (int)tmpStepsRef, Tools.cutValue(tmpStepsPercentRef), Tools.cutValue(tmpTimeRef), Tools.cutValue(tmpTimePercentRef));
			} catch (Exception e) {
				overlord.log(lang.getText("LOGentryLNGexc")+" "+"QST_entry040", "error", true);
			}
			
			//String text = " R Production (#): "+(int)tmpStepsRef + " ("+Tools.cutValue(tmpStepsPercentRef) +
			//		"%) | \u03C4: "+ Tools.cutValue(tmpTimeRef) + " ("+Tools.cutValue(tmpTimePercentRef)+"%)" ;
			note.addTextLineNL(strB, "text");

			strB = "err.";
			try {
				strB = String.format(lang.getText("QST_entry041")
						, (int)tmpStepsKnock, Tools.cutValue(tmpStepsPercentKnock), Tools.cutValue(tmpTimeKnock), Tools.cutValue(tmpTimePercentKnock));
			} catch (Exception e) {
				overlord.log(lang.getText("LOGentryLNGexc")+" "+"QST_entry041", "error", true);
			}
			
			//String text = " K Production (#): "+(int)tmpStepsKnock + " ("+Tools.cutValue(tmpStepsPercentKnock) +
			//		"%) | \u03C4: "+ Tools.cutValue(tmpTimeKnock) + " ("+Tools.cutValue(tmpTimePercentKnock)+"%)" ;
			note.addTextLineNL(strB, "text");

			diffSteps = tmpStepsRef - tmpStepsKnock;
			signS = "+";
			if(diffSteps > 0)
				signS = "-";

			diffTime = tmpTimeRef - tmpTimeKnock;
			signT = "+";
			if(diffTime > 0)
				signT = "-";

			strB = "err.";
			try {
                strB = String.format(lang.getText("QST_entry042")
						, signS, (int)(Math.abs(tmpStepsRef - tmpStepsKnock)), signS, Tools.cutValue(Math.abs(tmpStepsPercentRef - tmpStepsPercentKnock))
						, signT, Tools.cutValue(Math.abs(tmpTimeRef - tmpTimeKnock)), signT, Tools.cutValue(Math.abs(tmpTimePercentRef - tmpTimePercentKnock)));
			} catch (Exception e) {
				overlord.log(lang.getText("LOGentryLNGexc")+" "+"QST_entry042", "error", true);
			}
			String textDeltaProduction = strB;
			//String textDeltaProduction = "   \u0394Prod. :  "+signS+(int)(Math.abs(tmpStepsRef - tmpStepsKnock)) + " ("+signS+Tools.cutValue(Math.abs(tmpStepsPercentRef - tmpStepsPercentKnock)) +
			//		"%) | \u0394\u03C4: "+signT+ Tools.cutValue(Math.abs(tmpTimeRef - tmpTimeKnock)) + " ("+signT+Tools.cutValue(Math.abs(tmpTimePercentRef - tmpTimePercentKnock))+"%)" ;

			//text = " \u0394 Production (#): "+(int)(Math.abs(tmpStepsRef - tmpStepsKnock)) + " ("+Tools.cutValue(Math.abs(tmpStepsPercentRef - tmpStepsPercentKnock)) +
			//		"%) | \u0394\u03C4: "+ Tools.cutValue(Math.abs(tmpTimeRef - tmpTimeKnock)) + " ("+Tools.cutValue(Math.abs(tmpTimePercentRef - tmpTimePercentKnock))+"%)" ;
			//note.addTextLineNL(text, "text");

			tmpStepsRef = result.get(0).transitionsStatistics.get(transIndex).get(3);
			tmpStepsKnock = result.get(1).transitionsStatistics.get(transIndex).get(3);

			strB = "err.";
			try {
				strB = String.format(lang.getText("QST_entry043"), (int)tmpStepsRef, (int)tmpStepsKnock);
			} catch (Exception e) {
				overlord.log(lang.getText("LOGentryLNGexc")+" "+"QST_entry043", "error", true);
			}
			
			//String text = " R Fired (#): "+(int)tmpStepsRef + "  |  " + " K Fired (#): "+(int)tmpStepsKnock;
			note.addTextLineNL(strB, "text");

			diffSteps = tmpStepsRef - tmpStepsKnock;
			signS = "+";
			if(diffSteps > 0)
				signS = "-";

			strB = "err.";
			try {
                strB = String.format(lang.getText("QST_entry044"), signS, (int)(Math.abs(tmpStepsRef - tmpStepsKnock)));
			} catch (Exception e) {
				overlord.log(lang.getText("LOGentryLNGexc")+" "+"QST_entry044", "error", true);
			}
			String textDeltaFire = strB;
			//String textDeltaFire = "   \u0394Fired :  "+signS+(int)(Math.abs(tmpStepsRef - tmpStepsKnock));

			note.addTextLineNL(textDeltaInactive, "text");
			note.addTextLineNL(textDeltaActive, "text");
			note.addTextLineNL(textDeltaProduction, "text");
			note.addTextLineNL(textDeltaFire, "text");
			
			note.addTextLineNL("", "text");
			transIndex++;
		}
		note.addTextLineNL("", "bold");
		note.addTextLineNL(lang.getText("QST_entry045"), "bold");
		int placeIndex = 0;
		for(PlaceXTPN place : places) {
			note.addTextLine(lang.getText("QST_entry046")+" ", "text");
			note.addTextLine(""+placeIndex, "bold");
			note.addTextLine( " ("+place.getName()+")", "bold");
			note.addTextLine(lang.getText("QST_entry047")+" ", "text");
			note.addTextLineNL(getPlaceType(place), "bold");

			double avgTokensRef = result.get(0).avgTokens.get(placeIndex);
			note.addTextLine(lang.getText("QST_entry048"), "bold");
			note.addTextLineNL(Tools.cutValue(avgTokensRef), "text");

			double avgTokensKnock = result.get(1).avgTokens.get(placeIndex);
			note.addTextLine(lang.getText("QST_entry049"), "bold");
			note.addTextLineNL(Tools.cutValue(avgTokensKnock), "text");
			placeIndex++;
		}

		note.setCaretFirstLine();
		note.setVisible(true);

	}

	private String getTransType(TransitionXTPN transition) {
		if(transition.isAlphaModeActive() && transition.isBetaModeActive()) {
			return "XTPN";
		} else if(transition.isAlphaModeActive()) {
			return "TPN";
		} else if(transition.isBetaModeActive()) {
			return "DPN";
		} else {
			return "classical PN";
		}
	}

	private String getPlaceType(PlaceXTPN place) {
		if(place.isGammaModeActive()) {
			return "time-place";
		} else {
			return "classical place";
		}
	}
}
