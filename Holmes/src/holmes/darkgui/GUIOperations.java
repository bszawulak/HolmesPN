package holmes.darkgui;

import holmes.utilities.DiagnosticLog;

import java.awt.Color;
import java.awt.image.BufferedImage;
import java.io.BufferedReader;
import java.io.File;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.LinkOption;
import java.util.ArrayList;

import javax.imageio.ImageIO;
import javax.swing.JFileChooser;
import javax.swing.JOptionPane;
import javax.swing.filechooser.FileFilter;

import holmes.adam.mct.Runner;
import holmes.analyse.InvariantsCalculator;
import holmes.files.clusters.Rprotocols;
import holmes.files.io.ProjectReader;
import holmes.files.io.ProjectWriter;
import holmes.petrinet.data.PetriNet;
import holmes.petrinet.data.PetriNet.GlobalFileNetType;
import holmes.petrinet.data.PetriNet.GlobalNetType;
import holmes.petrinet.elements.Arc;
import holmes.petrinet.elements.ElementLocation;
import holmes.petrinet.elements.Place;
import holmes.petrinet.elements.Transition;
import holmes.utilities.HolmesFileView;
import holmes.utilities.Tools;
import holmes.varia.Check;
import holmes.workspace.ExtensionFileFilter;

import static holmes.graphpanel.EditorResources.*;

/**
 * Klasa odpowiedzialna za meta-obsługę wszystkich metod wejścia-wyjścia i paru innych, dla GUIManager.
 * W ogólności, inne elementy interfejsu wywołują zawarte tutaj metody, a z nich sterowania w miarę 
 * potrzeby idzie dalej, aby zrealizować daną funkcję programu.
 * Krótko: kiedyś wszystkie metody tu zawarte były w klasie GUIManager. Ale zrobiło się tam zbyt tłoczno.
 * Wciąż z resztą jest.
 */
public class GUIOperations {
	private static final GUIManager overlord = GUIManager.getDefaultGUIManager();
	private static final LanguageManager lang = GUIManager.getLanguageManager();
	/**
	 * Konstruktor domyślny obiektu klasy GUIOperations. A nóż do czegoś się przyda...
	 */
	public GUIOperations() {

	}
	
	/**
	 * Konstruktor główny obiektu klasy GUIOperations. Pobiera obiekt GUIManagera.
	 * @param mastah GUIManager
	 */
	public GUIOperations(GUIManager mastah) {
		this();
	}
	
	/**
	 * Metoda odpowiedzialna za import projektu z plików programów zewnętrznych.
	 * Obsługuje między innymi sieci zwykłe i czasowe programu Snoopy oraz sieci
	 * w formacie programu INA.
	 */
	public void importNetwork() {
		String lastPath = overlord.getLastPath();
		FileFilter[] filters = new FileFilter[5];
		filters[0] = new ExtensionFileFilter("All supported Snoopy files", new String[] { "SPPED", "SPEPT", "SPTPT", "PN", "XPN" });
		filters[1] = new ExtensionFileFilter("Snoopy Petri Net file (.spped), (.pn)", new String[] { "SPPED" , "PN", "XPN" });
		filters[2] = new ExtensionFileFilter("Snoopy Extended PN file (.spept), (.xpn)", new String[] { "SPEPT","XPN" });
		filters[3] = new ExtensionFileFilter("Snoopy Time PN file (.sptpt)", new String[] { "SPTPT" });
		filters[4] = new ExtensionFileFilter(".pnt - INA PNT file (.pnt)", new String[] { "PNT" });
		String selectedFile = Tools.selectFileDialog(lastPath, filters,  "Select PN", "Select petri net file", "");
		if(selectedFile.isEmpty())
			return;
		
		File file = new File(selectedFile);
		if(!file.exists())
			return;
		
		boolean status = overlord.getWorkspace().getProject().loadFromFile(file.getPath());
		if(status) {
			overlord.setLastPath(file.getParentFile().getPath());
			overlord.getSimulatorBox().createSimulatorProperties(false);
			overlord.getFrame().setTitle(
					"Holmes "+overlord.getSettingsManager().getValue("holmes_version")+
					"  "+Tools.getFileName(file));
		}
	}
	
	/**
	 * Metoda odpowiedzialna za otwieranie pliku z zapisaną siecią w formacie .abyss lub pliku projektu
	 */
	public void selectAndOpenHolmesProject() {
		String lastPath = overlord.getLastPath();
		JFileChooser fc;
		if(lastPath==null)
			fc = new JFileChooser();
		else
			fc = new JFileChooser(lastPath);
		
		fc.setFileView(new HolmesFileView());
		FileFilter holmesProjFilter = new ExtensionFileFilter("Holmes Project file (.project)", new String[] { "PROJECT" });
		FileFilter projFilter = new ExtensionFileFilter("Old project file (.apf)", new String[] { "APF" });
		FileFilter abyssFilter = new ExtensionFileFilter("Abyss Petri Net (.abyss)", new String[] { "ABYSS" });

		fc.setFileFilter(holmesProjFilter);
		fc.addChoosableFileFilter(holmesProjFilter);
		fc.addChoosableFileFilter(projFilter);
		fc.addChoosableFileFilter(abyssFilter);
		fc.setAcceptAllFileFilterUsed(false);
		if (fc.showOpenDialog(overlord.getFrame()) != JFileChooser.APPROVE_OPTION)
			return;
		File file = fc.getSelectedFile();
		if (file == null || file.getPath().isBlank())
			return;
		if (fc.getFileFilter() == holmesProjFilter)
			file = resolveOpenFile(file, ".project");
		if (fc.getFileFilter() != abyssFilter || !file.getName().endsWith(".abyss")) {
			openHolmesProject(file);
		} else if (file.isFile() && overlord.getWorkspace().getProject().loadFromFile(file.getPath())) {
			overlord.setLastPath(file.getAbsoluteFile().getParent());
			overlord.log(lang.getText("GUIO_openProject001"), "text", true);
			setFileTitle(file.getName());
		}
	}

	/** Prefer an exact selection. For a pasted name, tolerate trailing whitespace and a missing .project.
	 * Dots can be part of a name (e.g. experiment_v2.5). Never retry a failed read
	 * with a different file or reinterpret a request for a legacy project.
	 */
	public static File resolveOpenFile(File selected, String extension) {
		if (selected == null || selected.getName().isBlank() || !".project".equals(extension))
			return selected;
		String literal = selected.getName();
		String clean = literal.stripTrailing();
		String name = clean.toLowerCase(java.util.Locale.ROOT);
		if (name.endsWith(".apf") || name.endsWith(".abyss"))
			return selected;
		try {
			File file = selected;
			if (!clean.equals(literal)) {
				// A pasted trailing space makes toPath() fail on Windows. On systems
				// that allow such names, an existing literal selection still wins.
				try {
					if (!Files.notExists(selected.toPath(), LinkOption.NOFOLLOW_LINKS))
						return selected;
				} catch (InvalidPathException trailingSpace) {
					// Validate the cleaned path below. Only the last component changes.
				}
				file = new File(selected.getParentFile(), clean);
				if (Files.isRegularFile(file.toPath()))
					return file;
			}
			if (!name.endsWith(extension) && Files.notExists(file.toPath(), LinkOption.NOFOLLOW_LINKS)) {
				File candidate = new File(file.getPath() + extension);
				if (Files.isRegularFile(candidate.toPath()))
					return candidate;
			}
		} catch (InvalidPathException | SecurityException ignored) {
			// Leave error reporting for the original selection to the normal reader.
		}
		return selected;
	}

	private boolean graphicalSimulationBusy() {
		return overlord.reset.isSimulatorActiveWarning(lang.getText("GUIR_reset001"), "Warning")
				|| overlord.reset.isXTPNSimulatorActiveWarning(lang.getText("GUIR_reset002"), "Warning");
	}

	private void openHolmesProject(File file) {
		if (graphicalSimulationBusy()) {
			DiagnosticLog.start("project.open", "interactive=true").cancel("reason=simulation_active");
			return;
		}
		GUIController controller = GUIController.access();
		boolean refresh = controller.canRefresh();
		ProjectReader reader = new ProjectReader();
		boolean success = false;
		controller.setRefresh(false);
		try {
			success = reader.readProject(file.getPath(), details -> confirmRecovery(file, details));
		} finally {
			controller.setRefresh(success || refresh);
		}
		if (!success) {
			String error = reader.getReadError();
			if (error != null && !error.isBlank())
				showProjectError("SM5_openFailed", file, error);
			return;
		}

		if (reader.wasRecovered()) {
			overlord.getWorkspace().getProject().setFileName("");
			overlord.markNetChange();
			setFileTitle(lang.getText("SM5_copy") + " — " + file.getName());
			overlord.log(lang.getText("SM5_recoveredLog"), "warning", true);
		} else {
			rememberProjectFile(file);
			overlord.log(lang.getText("GUIO_openProject001"), "text", true);
		}
		overlord.subnetsGraphics.resizePanels();
	}

	private void setFileTitle(String label) {
		overlord.getFrame().setTitle("Holmes " + overlord.getSettingsManager().getValue("holmes_version")
				+ "  " + label);
	}

	private void rememberProjectFile(File file) {
		overlord.getWorkspace().getProject().setFileName(file.getName());
		overlord.markNetSaved();
		overlord.setLastPath(file.getAbsoluteFile().getParent());
		setFileTitle(file.getName());
	}

	private javax.swing.JScrollPane fileDetails(File file, String details) {
		javax.swing.JTextArea text = new javax.swing.JTextArea(file.getName() + "\n" + details);
		text.setEditable(false);
		text.setLineWrap(true);
		text.setWrapStyleWord(true);
		text.setColumns(57);
		text.setRows(Math.min(13, text.getLineCount() + 2));
		text.setCaretPosition(0);
		return new javax.swing.JScrollPane(text);
	}

	private boolean confirmRecovery(File file, String warnings) {
		Object[] options = {lang.getText("SM5_recover"), lang.getText("cancel")};
		Object[] message = {lang.getText("SM5_recoveryDetails"), fileDetails(file, warnings)};
		return JOptionPane.showOptionDialog(overlord.getFrame(), message, lang.getText("SM5_recovery"),
				JOptionPane.DEFAULT_OPTION, JOptionPane.WARNING_MESSAGE, null, options, options[1]) == 0;
	}

	private void showProjectError(String key, File file, String details) {
		if (details == null || details.isBlank())
			details = lang.getText("SM5_checkFile");
		JOptionPane.showMessageDialog(overlord.getFrame(), fileDetails(file, details), lang.getText(key),
				JOptionPane.ERROR_MESSAGE);
	}
	
	/**
	 * Metoda odpowiedzialna za eksport sieci do pliku w formacie programu INA.
	 */
	public void exportAsPNT() {
		String lastPath = overlord.getLastPath();
		FileFilter[] filters = new FileFilter[1];
		filters[0] = new ExtensionFileFilter("INA PNT file (.pnt)", new String[] { "PNT" });
		String selectedFile = Tools.selectFileDialog(lastPath, filters, "Save", "", exportName());
		if(selectedFile.isEmpty())
			return;
		
		exportNetwork(new File(selectedFile), ".pnt");
	}

	private String exportName() {
		String name = overlord.getWorkspace().getProject().getFileName();
		return name == null ? "" : name.replaceFirst("(?i)\\.(project|apf)$", "");
	}

	private boolean exportNetwork(File file, String extension) {
		File target = withExtension(file, extension);
		if (!Tools.overwriteDecision(target.getPath()))
			return false;
		PetriNet net = overlord.getWorkspace().getProject();
		boolean status = switch (extension) {
			case ".spped" -> net.saveAsSPPED(target.getPath());
			case ".spept" -> net.saveAsSPEPT(target.getPath());
			case ".sptpt" -> net.saveAsSPTPT(target.getPath());
			case ".pnt" -> net.saveAsPNT(target.getPath());
			default -> false;
		};
		if (status)
			overlord.setLastPath(target.getAbsoluteFile().getParent());
		return status;
	}
	
	/**
	 * Metoda odpowiedzialna za zapis wygenerowanych inwariantów do pliku programu INA.
	 * @param t_inv (<b>boolean</b>) true, jeśli zapisujemy t-inwarianty.
	 * @return (<b>boolean</b>) - true, jeśli operacja przebiegła bez problemów.
	 */
	public boolean exportGeneratedInvariants(boolean t_inv) {
		String lastPath = overlord.getLastPath();
		int result = 0;
		JFileChooser fc;
		if(lastPath==null)
			fc = new JFileChooser();
		else
			fc = new JFileChooser(lastPath);
		
		fc.setFileView(new HolmesFileView());
		FileFilter inaFilter = new ExtensionFileFilter("INA Invariants File (.inv)", new String[] { "INV" });
		FileFilter charlieFilter = new ExtensionFileFilter("Charlie Invariants File (.inv)", new String[] { "INV" });
		FileFilter csvFilter = new ExtensionFileFilter("Comma Separated Values (.csv)", new String[] { "CSV" });
		String fileExtension;
		fc.setFileFilter(inaFilter);
		fc.addChoosableFileFilter(inaFilter);
		fc.addChoosableFileFilter(charlieFilter);
		fc.addChoosableFileFilter(csvFilter);
		fc.setAcceptAllFileFilterUsed(false);
		int returnVal = fc.showSaveDialog(null);
		if (returnVal == JFileChooser.APPROVE_OPTION) {
			File file = fc.getSelectedFile();
			String description = fc.getFileFilter().getDescription();
			if (description.contains("INA")) {
				if(file.getPath().toLowerCase().contains(".inv"))
					fileExtension = "";
				else
					fileExtension = ".inv";
				
				result = overlord.getWorkspace().getProject().saveInvariantsToInaFormat(file.getPath() + fileExtension, t_inv);
			} else if (description.contains("Comma")) {
				if(file.getPath().toLowerCase().contains(".csv"))
					fileExtension = "";
				else
					fileExtension = ".csv";
				
				result = overlord.getWorkspace().getProject().saveInvariantsToCSV(file.getPath() + fileExtension, false, t_inv);
			} else if (description.contains("Charlie")) {
				if(file.getPath().toLowerCase().contains(".inv"))
					fileExtension = "";
				else
					fileExtension = ".inv";
				
				result = overlord.getWorkspace().getProject().saveInvariantsToCharlie(file.getPath() + fileExtension, t_inv);
			}
		}

		return result == 0;
	}
	
	/**
	 * Metoda odpowiedzialna za eksport projektu do pliku graficznego w określonym formacie.
	 */
	public void exportProjectToImage() {
		String lastPath = overlord.getLastPath();
		JFileChooser fc;
		if(lastPath==null)
			fc = new JFileChooser();
		else
			fc = new JFileChooser(lastPath);
		
		fc.setFileView(new HolmesFileView());
		FileFilter pngFilter = new ExtensionFileFilter("Portable Network Graphics (.png)", new String[] { "png" });
		FileFilter bmpFilter = new ExtensionFileFilter("Bitmap Image File (.bmp)", new String[] { "bmp" });
		FileFilter jpegFilter = new ExtensionFileFilter("JPEG Image File (.jpeg)", new String[] { "jpeg" });
		FileFilter jpgFilter = new ExtensionFileFilter("JPEG Image File (jpg)", new String[] { "jpg" });
		fc.setFileFilter(pngFilter);
		fc.addChoosableFileFilter(pngFilter);
		fc.addChoosableFileFilter(bmpFilter);
		fc.addChoosableFileFilter(jpegFilter);
		fc.addChoosableFileFilter(jpgFilter);
		fc.setAcceptAllFileFilterUsed(false);
		if (fc.showSaveDialog(null) == JFileChooser.APPROVE_OPTION) {
			File file = fc.getSelectedFile();
			String ext = "";
			String extension = fc.getFileFilter().getDescription();
			if (extension.toLowerCase().contains(".png")) {
				ext = ".png";
			}
			if (extension.toLowerCase().contains(".bmp")) {
				ext = ".bmp";
			}
			if (extension.toLowerCase().contains(".jpeg") || extension.contains(".jpg")) {
				ext = ".jpeg";
			}
			//int index = 0;
			String fullPath = "";
			for (BufferedImage bi : overlord.getWorkspace().getProject().getImagesFromGraphPanels()) {
				try {
					String ext2 = "";
					String path = file.getPath();
					if(ext.equals(".png") && !(path.contains(".png"))) ext2 = ".png";
					if(ext.equals(".bmp") && !file.getPath().contains(".bmp")) ext2 = ".bmp";
					if(ext.equals(".jpeg") && !file.getPath().contains(".jpeg")) ext2 = ".jpeg";
					if(ext.equals(".jpeg") && !file.getPath().contains(".jpg")) ext2 = ".jpg";
					
					String fileName = file.getName();
					String pathOutput = file.getAbsolutePath().substring(0, 
							file.getAbsolutePath().lastIndexOf(File.separator)) + "//";
					fullPath = pathOutput+fileName+ext2;
					
					ImageIO.write(bi, ext.substring(1), new File(fullPath));
					//index++;
				} catch (IOException ex) {
					overlord.log(lang.getText("LOGentry00014")+fullPath, "error", true);
				}
			}
			overlord.setLastPath(file.getParentFile().getPath());
		}
	}

	/**
	 * Metoda odpowiedzialna za zapis projektu sieci do pliku natywnego aplikacji..
	 * @return (<b>boolean</b>) - status operacji: true jeśli nie było problemów.
	 */
	@SuppressWarnings("UnusedReturnValue")
	public boolean saveAsAbyssFile() {
		return chooseProjectFile(false);
	}

	/** Eksport do pliku sieci nie zastępuje zapisu projektu przed zamknięciem. */
	boolean saveBeforeDiscard() {
		return chooseProjectFile(true);
	}

	private boolean chooseProjectFile(boolean fullProjectOnly) {
		boolean status = false;
		String lastPath = overlord.getLastPath();
		JFileChooser fc;
		if(lastPath==null)
			fc = new JFileChooser();
		else
			fc = new JFileChooser(lastPath);
		
		fc.setFileView(new HolmesFileView());
		FileFilter holmesProjFilter = new ExtensionFileFilter("Holmes Project file (.project)", new String[] { "PROJECT" });
		FileFilter projFilter = new ExtensionFileFilter("Old Project file (.apf)", new String[] { "APF" });
		FileFilter abyssFilter = new ExtensionFileFilter("Abyss Petri Net (.abyss)", new String[] { "ABYSS" });

		fc.setFileFilter(holmesProjFilter);
		fc.addChoosableFileFilter(holmesProjFilter);
		fc.addChoosableFileFilter(projFilter);
		if (!fullProjectOnly)
			fc.addChoosableFileFilter(abyssFilter);
		fc.setAcceptAllFileFilterUsed(false);
		if (fc.showSaveDialog(overlord.getFrame()) == JFileChooser.APPROVE_OPTION) {
			File file = fc.getSelectedFile();
			if (file == null || file.getPath().isBlank())
				return false;
			if (fc.getFileFilter() == holmesProjFilter)
				return saveHolmesProject(file, ".project");
			if (fc.getFileFilter() == projFilter)
				return saveHolmesProject(file, ".apf");
			if (!fullProjectOnly && fc.getFileFilter() == abyssFilter) {
				File target = withExtension(file, ".abyss");
				if (!Tools.overwriteDecision(target.getPath()))
					return false;
				status = overlord.getWorkspace().getProject().saveAsAbyss(target.getPath());
				if (status)
					overlord.setLastPath(target.getAbsoluteFile().getParent());
			}
		}
		return status;
	}
	
	/** Wspólna ścieżka zapisu projektu, także z opcji Save and continue. */
	boolean saveHolmesProject(File file, String extension) {
		if (graphicalSimulationBusy()) {
			DiagnosticLog.start("project.save", "").cancel("reason=simulation_active");
			return false;
		}
		File target = withExtension(file, extension);
		if (!Tools.overwriteDecision(target.getPath())) {
			DiagnosticLog.start("project.save", "").cancel("reason=overwrite_declined");
			return false;
		}
		ProjectWriter writer = new ProjectWriter();
		if (!writer.writeProject(target.getPath())) {
			showProjectError("SM5_saveFailed", target, writer.getWriteError());
			return false;
		}
		rememberProjectFile(target);
		return true;
	}

	private File withExtension(File file, String extension) {
		return file.getName().toLowerCase(java.util.Locale.ROOT).endsWith(extension)
				? file : new File(file.getPath() + extension);
	}

	/**
	 * Metoda ogólnego zapisu, pozwala wybrać format wyjściowy. Domyślnie SPPED.
	 * @return (<b>boolean</b>) - status operacji: true jeśli nie było problemów.
	 */
	public boolean saveAsGlobal() {
		String lastPath = overlord.getLastPath();
		FileFilter[] filters = new FileFilter[6];
		
		filters[0] = new ExtensionFileFilter("All supported Snoopy files", new String[] { "SPPED", "SPEPT", "SPTPT" });
		filters[1] = new ExtensionFileFilter("Snoopy Petri Net (.spped)", new String[] { "SPPED" });
		filters[2] = new ExtensionFileFilter("Snoopy Extended Petri Net (.spept)", new String[] { "SPEPT" });
		filters[3] = new ExtensionFileFilter("Snoopy Time Petri Net (.sptpt)", new String[] { "SPTPT" });
		filters[4] = new ExtensionFileFilter("Holmes Project File (.project)", new String[] { "PROJECT" });
		filters[5] = new ExtensionFileFilter("INA PNT format (.pnt)", new String[] { "PNT" });

		String selectedFile = Tools.selectNetSaveFileDialog(lastPath, filters, "Save", "", exportName());
		if(selectedFile.isEmpty()) {
			return false;
		}
		
		String extension = Tools.lastExtension;
		if(extension == null || extension.isEmpty()) {
			JOptionPane.showMessageDialog(null, lang.getText("GUIO_messageBox001"), lang.getText("error"), JOptionPane.ERROR_MESSAGE);
			overlord.log(lang.getText("LOGentry00015")+extension, "error", true);
			return false;
		}

		extension = checkFileFormatCorrectness(extension);

		if (extension.contains(".project"))
			return saveHolmesProject(new File(selectedFile), ".project");
		for (String suffix : new String[]{".spped", ".spept", ".sptpt", ".pnt"}) {
			if (extension.contains(suffix))
				return exportNetwork(new File(selectedFile), suffix);
		}
		return false;
	}

	/**
	 * Metoda sprawdza, czy wybrany format zapisu się nadaje.
	 * @param extension String - wybrany format pliku
	 * @return String - format, który będzie użyty
	 */
	private String checkFileFormatCorrectness(String extension) {
		if(overlord.getSettingsManager().getValue("editorExportCheckAndWarning").equals("0"))
			return extension; //stop whining mode ON
		
		if(extension.contains(".project"))
			return extension; //always right! ;)
		
		if(extension.contains("all supported")) {
			extension = "snoopy petri net (.spped)";
			Tools.lastExtension = extension;
		}
		
		GlobalNetType netType = Check.getSuggestedNetType();
		
		String fileFormat;
		String additionalWhining = "";
		String netRealName ;
		if(netType != null) {
			GlobalFileNetType suggestion = Check.suggestesFileFormat(netType);
			fileFormat = Check.getExtension(suggestion);
			fileFormat = fileFormat.toLowerCase();
			netRealName = Check.getNetName(netType);
			if(Check.isHierarchical()) {
				additionalWhining = lang.getText("GUIO_warning001");
			}
		} else {
			netRealName = "Unknown";
			fileFormat = "Holmes Project file";
			additionalWhining = lang.getText("GUIO_warning002");
		}
		
		if(extension.toLowerCase().contains(fileFormat) && additionalWhining.isEmpty()) {
			return extension;
		} else {
			if(fileFormat.equals(".project"))
				fileFormat = "Holmes project file (.project)";

			String strB = "err.";
			try {
				strB = String.format(lang.getText("GUIO_warning003"), extension, netRealName, fileFormat, additionalWhining);
			} catch (Exception e) {
				overlord.log(lang.getText("LOGentryLNGexc")+" "+"GUIO_warning003", "error", true);
			}

			Object[] options = {lang.getText("GUIO_entry101op1"), lang.getText("GUIO_entry101op2")
					, lang.getText("GUIO_entry101op3"), lang.getText("GUIO_entry101op4"),};
			int n = JOptionPane.showOptionDialog(null,
					strB, lang.getText("GUIO_warning003title"), JOptionPane.YES_NO_OPTION,
					JOptionPane.WARNING_MESSAGE, null, options, options[0]);

			if (n == 0) {
				return extension;
			} else if (n == 1) {
				return "."+fileFormat;
			} else if (n == 2) {
				return ".project";
			} else {
				return "";
			}	
		}
	}
	
	/**
	 * Metoda odpowiedzialna za wczytywanie inwariantów z pliku.
	 * @param t_inv (<b>boolean</b>) true, jeśli chodzi o t-inwarianty.
	 * @return (<b>boolean</b>), true jeśli operacja się powiodła.
	 */
	public boolean loadExternalAnalysis(boolean t_inv) {
		String lastPath = overlord.getLastPath();
		FileFilter[] filters = new FileFilter[1];
		if(t_inv)
			filters[0] = new ExtensionFileFilter("T-invariants file (.inv)", new String[] { "INV" });
		else
			filters[0] = new ExtensionFileFilter("P-invariants file (.inv)", new String[] { "INV" });
		
		String selectedFile = Tools.selectFileDialog(lastPath, filters, lang.getText("GUIO_button001"), lang.getText("GUIO_button001b"), "");
		if(selectedFile.isEmpty())
			return false;
		
		File file = new File(selectedFile);
		if(!file.exists()) {
			return false;
		}

		PetriNet project = overlord.getWorkspace().getProject();
		boolean status = project.loadTPinvariantsFromFile(file.getPath(), t_inv);
		if(!status) {
			return false;
		}
		
		if(t_inv) {
			overlord.getT_invBox().showT_invBoxWindow(project.getT_InvMatrix());
			overlord.getSimulatorBox().createSimulatorProperties(false);
		} else {
			overlord.getP_invBox().showP_invBoxWindow(project.getP_InvMatrix());
		}
		return true;
	}
	
	/**
	 * Metoda uruchamia sekwencję zdarzeń prowadząca do wygenerowania inwariantów
	 * za pomocą programu INA działającego jako niezależna aplikacja. Zaleca się
	 * nie zaglądanie jak i co ona robi (metoda, nie INA), gdyż może to doprawadziź
	 * do słabszych duchem programistów do rozstroju nerwowego, szczególnie w kontekscie
	 * operacji na plikach.
	 * @param t_inv (<b>boolean</b>) true, jeśli mają być liczone t-inwarianty, false: p-inwarianty.
	 */
	@SuppressWarnings("all")
	public void generateINAinvariants(boolean t_inv) {
		String stars = "************************************************************************************************";
		String toolPath = overlord.getToolPath();
		File tmpPNTfile = new File(toolPath+"siec.pnt");
		String x = tmpPNTfile.getPath();
		overlord.getWorkspace().getProject().saveAsPNT(x); //zakończono zapis do pliku .pnt
		long size = tmpPNTfile.length(); //124 dla nieistniejącej (pustej) sieci
		if(size <154) {
			String msg = lang.getText("GUIO_inaInv001") + x + lang.getText("GUIO_inaInv002");
			JOptionPane.showMessageDialog(null, msg, lang.getText("GUIO_inaInv003"), JOptionPane.ERROR_MESSAGE);
			overlord.log(msg, "error", true);
			overlord.accessInvariantsWindow().setGeneratorStatus(false);
			return;
		}
		
		File inaExe = new File(toolPath+"INAwin32.exe");
		File batFile = new File(toolPath+"ina.bat");
		File commandFile = new File(toolPath+"COMMAND.ina");
		if(!t_inv)
			commandFile = new File(toolPath+"COMMANDp.ina");
		
		String holmesPath = overlord.getHolmesPath();
		if(inaExe.exists() && commandFile.exists()) {
			try {
				JOptionPane.showMessageDialog(null, lang.getText("GUIO_inaInv004"), lang.getText("GUIO_inaInv005"), JOptionPane.INFORMATION_MESSAGE);
				overlord.log(stars, "text", false);
				overlord.log(lang.getText("LOGentry00016"), "text", true);
				//kopiowanie plików:
				Tools.copyFileByPath(inaExe.getPath(), holmesPath+"\\INAwin32.exe");
				Tools.copyFileByPath(batFile.getPath(), holmesPath+"\\ina.bat");
				Tools.copyFileByPath(commandFile.getPath(), holmesPath+"\\COMMAND.ina");
				Tools.copyFileByPath(tmpPNTfile.getPath(), holmesPath+"\\siec.pnt");
				
				tmpPNTfile.delete();
				
				String[] command = {"ina.bat"};
			    ProcessBuilder b = new ProcessBuilder(command);
			    Process proc;
			
				proc = b.start();
				BufferedReader in = new BufferedReader(new InputStreamReader(proc.getInputStream()));
				while (in.readLine() != null) ; 
				//while (in.readLine() != null) ;
				Thread.sleep(200);
				proc.destroy();
				
				new File(holmesPath+"\\INAwin32.exe").delete();
				new File(holmesPath+"\\ina.bat").delete();
				new File(holmesPath+"\\COMMAND.ina").delete();
				new File(holmesPath+"\\siec.pnt").delete();
				
				File t1 = new File(holmesPath+"\\SESSION.ina");
				File t2 = new File(holmesPath+"\\OPTIONS.ina");
				File t3 = new File(holmesPath+"\\INVARI.hlp");
				if(t1.exists())
					t1.delete();
				if(t2.exists())
					t2.delete();
				if(t3.exists())
					t3.delete();
				overlord.log(lang.getText("LOGentry00017"), "text",true);
			} catch (Exception e) {
				String msg = lang.getText("GUIO_inaInv006");
				JOptionPane.showMessageDialog(null, msg, lang.getText("critError"), JOptionPane.ERROR_MESSAGE);
				overlord.log(msg, "error", true);
				overlord.log(stars, "text", false);
				overlord.accessInvariantsWindow().setGeneratorStatus(false);
				return;
			}
			
			// check whether the file with T-invariants has been generated
			File invariantsFile = new File("siec.inv");
			if (!invariantsFile.exists()) {
				String msg = lang.getText("GUIO_inaInv007");
				JOptionPane.showMessageDialog(null,msg,	lang.getText("critError"),JOptionPane.ERROR_MESSAGE);
				overlord.log(msg, "error", true);
				overlord.accessInvariantsWindow().setGeneratorStatus(false);
				return;
			}
			
			//wczytywanie inwariantów do systemu:
			PetriNet project = overlord.getWorkspace().getProject();
			boolean status = project.loadTPinvariantsFromFile(invariantsFile.getPath(), t_inv);
			if(!status) {
				return;
			}
			
			if(t_inv) {
				overlord.getT_invBox().showT_invBoxWindow(project.getT_InvMatrix());
				overlord.getSimulatorBox().createSimulatorProperties(false);
			} else {
				overlord.getP_invBox().showP_invBoxWindow(project.getP_InvMatrix());
			}
		
			//co dalej z plikiem?
			String lastPath = overlord.getLastPath();
			Object[] options = {lang.getText("GUIO_inaInv008"), lang.getText("GUIO_inaInv009"),};
			int n = JOptionPane.showOptionDialog(null,
							lang.getText("GUIO_inaInv010"),
							lang.getText("GUIO_inaInv011"), JOptionPane.YES_NO_OPTION,
							JOptionPane.QUESTION_MESSAGE, null, options, options[0]);
			if (n == 0) { //save the file
				FileFilter[] filters = new FileFilter[1];
				filters[0] = new ExtensionFileFilter("INA Invariants file (.inv)",  new String[] { "INV" });
				String selectedFile = Tools.selectFileDialog(lastPath, filters, lang.getText("save"),
						lang.getText("GUIO_inaInv012"), "");
				
				if(!selectedFile.equals("")) { //jeśli wskazano plik
					File file = new File(selectedFile);
					String ext = "";
					if(!file.getPath().contains(".inv"))
						ext = ".inv";
					File properName = new File(file.getPath() + ext);
					Tools.copyFileDirectly(invariantsFile, properName);
				}
			}
			overlord.log(lang.getText("LOGentry00018"), "text", true);
			overlord.log(stars, "text", false);
			invariantsFile.delete();
			overlord.accessInvariantsWindow().setGeneratorStatus(false);
		} else { //brak plikow
			overlord.accessInvariantsWindow().setGeneratorStatus(false);
			String msg = lang.getText("GUIO_inaInv013");
			JOptionPane.showMessageDialog(null,msg,	lang.getText("GUIO_inaInv014"),JOptionPane.ERROR_MESSAGE);
			overlord.log(msg, "error", true);
		}
	}
	
	/**
	 * Metoda szybkiego wywoływania generatora inwariantów algorytmem wewnętrznym.
	 */
	public void fastGenerateTinvariants() {
		boolean status = overlord.accessInvariantsWindow().isGeneratorWorking;
		if(status) {
			JOptionPane.showMessageDialog(null, lang.getText("GUIO_invariants001"), lang.getText("GUIO_invariants002"),JOptionPane.WARNING_MESSAGE);
		} else {
			InvariantsCalculator invGenerator = new InvariantsCalculator(true);
			Thread myThread = new Thread(invGenerator);
			myThread.start();
		}
	}

	/**
	 * Metoda generująca najbardziej postawową wersję pliku zbiorów MCT.
	 */
	public void generateSimpleMCTFile() {
		String filePath = overlord.getTmpPath() + "input.csv";
		int result = overlord.getWorkspace().getProject().saveInvariantsToCSV(filePath, true, true);
		if(result == -1) {
			String msg = lang.getText("GUIO_mct001");
			JOptionPane.showMessageDialog(null,msg,	lang.getText("GUIO_mct002") ,JOptionPane.ERROR_MESSAGE);
			overlord.log(msg, "error", true);
			return;
		}
		
		try {
			overlord.log(lang.getText("LOGentry00019"),"text",true);
			Runner mctRunner = new Runner();
			String[] args = new String[1];
			args[0] = filePath;
			mctRunner.activate(args); //throwable
			String lastPath = overlord.getLastPath();
			
			FileFilter[] filters = new FileFilter[1];
			filters[0] = new ExtensionFileFilter("MCT sets file (.mct)",  new String[] { "MCT" });
			String selectedFile = Tools.selectFileDialog(lastPath, filters, lang.getText("save"), lang.getText("GUIO_mct003"), "");
			
			if(selectedFile.isEmpty()) { //jeśli nie wybrano lokalizacji, zostaje w tmp
				File csvFile = new File(filePath);
				csvFile.delete();
				
				JOptionPane.showMessageDialog(null,lang.getText("GUIO_mct004"),lang.getText("GUIO_mct005"), JOptionPane.INFORMATION_MESSAGE);
				overlord.log(lang.getText("LOGentry00020") + overlord.getTmpPath() + "input.csv.analysed.txt", "text", true);
			} else {
				File file = new File(selectedFile);
				
				String ext = "";
				if(!file.getPath().contains(".mct"))
					ext = ".mct";
				File properName = new File(file.getPath() + ext);
				File generatedMCT = new File(overlord.getTmpPath() + "input.csv.analysed.txt");
				Tools.copyFileDirectly(generatedMCT, properName);
				
				generatedMCT.delete();
				File csvFile = new File(filePath);
				csvFile.delete();
				//overlord.setLastPath(file.getParentFile().getPath());
				
				JOptionPane.showMessageDialog(null,lang.getText("GUIO_mct006"),lang.getText("GUIO_mct005") ,JOptionPane.INFORMATION_MESSAGE);
				overlord.log(lang.getText("LOGentry00020") + filePath, "text", true);
			}
		} catch (IOException e) {
			JOptionPane.showMessageDialog(null, lang.getText("GUIO_mct007"),
					lang.getText("GUIO_mct008"), JOptionPane.ERROR_MESSAGE);
			overlord.log(lang.getText("LOGentry00021") + e.getMessage(), "error", true);
		}
	}
	
	/**
	 * Metoda odpowiedzialna za obliczanie metryk Calinskiego-Harabasza dla klastrów sieci Petriego.
	 * @param howMany int - maksymalna liczba klastrów
	 * @param commandsValidate ArrayList[String] - lista wywołań w R do uruchomienia
	 * @return String - katalog z plikami miar
	 */
	public String generateAllCHindexes(int howMany, ArrayList<String> commandsValidate) {
		if(!overlord.getRStatus()) { //sprawda, czy Rscript.exe jest na miejscu
			overlord.checkRlangStatus(true); // zapytanie gdzie się podziewa Rscript.exe
			if(!overlord.getRStatus()) { //jeśli wciąż...
				return null;
			}
		}
		
		String CSVfilePath = selectionOfSource();
		if(CSVfilePath == null)
			return null;
		
		String dir_path = "";
		int c_number = howMany;
		try{
			int invNumber;
			if(overlord.getWorkspace().getProject().getT_InvMatrix() == null) {
				overlord.log(lang.getText("LOGentry00022") + howMany+ lang.getText("LOGentry00023"), "warning", true);
			} else {
				invNumber = overlord.getWorkspace().getProject().getT_InvMatrix().size();
				if(invNumber < howMany)
					howMany = invNumber;
			}
			
			//File test = new File(CSVfilePath);
			//String CSVDirectoryPath = test.getParent();

			Object[] options = {lang.getText("GUIO_clusters001"), lang.getText("GUIO_clusters002"),};
			int n = JOptionPane.showOptionDialog(null,
					lang.getText("GUIO_clusters003"),
					lang.getText("GUIO_clusters004"), JOptionPane.YES_NO_OPTION,
					JOptionPane.INFORMATION_MESSAGE, null, options, options[0]);
			if (n == 0) {
				String choosenDir = Tools.selectDirectoryDialog(overlord.getLastPath(), lang.getText("GUIO_clusters005"),
						lang.getText("GUIO_clusters006"));
				if(choosenDir.isEmpty()) {
					dir_path = overlord.getTmpPath();
					overlord.log(lang.getText("LOGentry00024") + dir_path, "text", true);
				} else {
					File dir = new File(choosenDir);
					dir_path = dir.getPath() + "//";
					
					Tools.copyFileByPath(CSVfilePath, dir_path+"cluster.csv");
					overlord.log(lang.getText("LOGentry00025")+dir_path, "text", true);
				}
			} else { //default one
				dir_path = overlord.getTmpPath();
				overlord.log(lang.getText("LOGentry00026") + dir_path, "text", true);
			}
			
			overlord.showConsole(true);
			dir_path = dir_path.replace("\\", "/");
			
			File test64 = new File(overlord.getSettingsManager().getValue("r_path64"));
			String r_path;
			if(test64.exists())
				r_path = overlord.getSettingsManager().getValue("r_path64");
			else {
				r_path = overlord.getSettingsManager().getValue("r_path");
				overlord.log(lang.getText("LOGentry00027"),"warning",true);
			}
			
			Rprotocols runnable = new Rprotocols(1);
			runnable.setForRunnableAllClusters(r_path, dir_path, "cluster.csv",
					"scripts\\f_CHindex.r", "scripts\\f_clusters_run.r", 
					"scripts\\f_CHindex_Pearson.r", "scripts\\f_clusters_Pearson_run.r", howMany, commandsValidate);
	        Thread thread = new Thread(runnable);
	        thread.start();
	        return dir_path;
		} catch (IOException e){
			String msg = lang.getText("GUIO_clusters007") + c_number + lang.getText("GUIO_clusters008") + dir_path;
			JOptionPane.showMessageDialog(null, msg, lang.getText("critError"), JOptionPane.ERROR_MESSAGE);
			overlord.log(msg, "error", true);
			overlord.log(e.getMessage(), "error", true);
			return null;
		}
	}
	
	/**
	 * Metoda odpowiedzialna za generowanie klastrowań na bazie inwariantów sieci.
	 * @param commandsValidate ArrayList[String] - lista wywołań w R do uruchomienia
	 * @return String - ścieżka do pliku cluster.csv na bazie którego powstały inne pliki
	 */
	public String generateClustersCase56(int howMany, ArrayList<String> commandsValidate) {
		if(!overlord.getRStatus()) { //sprawdź, czy Rscript.exe jest na miejscu
			overlord.checkRlangStatus(true); // zapytanie gdzie się podziewa Rscript.exe
			if(!overlord.getRStatus()) { //jeśli wciąż...
				return null;
			}
		}
		String CSVfilePath = selectionOfSource();
		if(CSVfilePath == null)
			return null;
		
		String dir_path = "";
		int c_number = howMany;
		try{
			int invNumber;
			if(overlord.getWorkspace().getProject().getT_InvMatrix() == null) {
				overlord.log(lang.getText("LOGentry00028")+howMany+lang.getText("LOGentry00029"), "warning", true);
			} else {
				invNumber = overlord.getWorkspace().getProject().getT_InvMatrix().size();
				if(invNumber < howMany)
					howMany = invNumber;
			}

			Object[] options = {lang.getText("GUIO_clusters009"), lang.getText("GUIO_clusters009b"), lang.getText("GUIO_clusters009c")};
			int n = JOptionPane.showOptionDialog(null,
					lang.getText("GUIO_clusters010"),
					lang.getText("GUIO_clusters004"), JOptionPane.YES_NO_OPTION,
					JOptionPane.INFORMATION_MESSAGE, null, options, options[0]);
			if (n == 0) {
				String choosenDir = Tools.selectDirectoryDialog(overlord.getLastPath(), lang.getText("GUIO_clusters011"),
						lang.getText("GUIO_clusters012"));
				if(choosenDir.isEmpty()) {
					dir_path = overlord.getTmpPath();
					overlord.log(lang.getText("LOGentry00030") + dir_path, "text", true);
				} else {
					File dir = new File(choosenDir);
					dir_path = dir.getPath() + "//";
					
					Tools.copyFileByPath(CSVfilePath, dir_path+"cluster.csv");
					overlord.log(lang.getText("LOGentry00030") + dir_path, "text", true);
				}
			} else if(n==1) { //default one
				dir_path = overlord.getTmpPath();
				overlord.log(lang.getText("LOGentry00030") + dir_path, "text", true);
			} else {
				return null;
			}
			
			overlord.showConsole(true);
			
			dir_path = dir_path.replace("\\", "/");
			
			Rprotocols runnable = new Rprotocols();
			runnable.setForRunnableAllClusters(overlord.getSettingsManager().getValue("r_path"), dir_path, "cluster.csv",
					"scripts\\f_clusters.r", "scripts\\f_clusters_run.r", 
					"scripts\\f_clusters_Pearson.r", "scripts\\f_clusters_Pearson_run.r", c_number, commandsValidate);
			runnable.setWorkingMode(0);
            Thread thread = new Thread(runnable);
            thread.start();
            
            return dir_path+"/"+"cluster.csv";
		} catch (Exception e) {
			String msg = lang.getText("GUIO_clusters013") + c_number+lang.getText("GUIO_clusters014")+dir_path;
			JOptionPane.showMessageDialog(null, msg, lang.getText("critError"),JOptionPane.ERROR_MESSAGE);
			overlord.log(msg, "error", true);
			overlord.log(e.getMessage(), "error", true);
			return null;
		}
	}
	
	/**
	 * Metoda zwraca ścieżkę do pliku CSV, najpierw jednak molestuje użytkownika celem
	 * określenia skąd ma ten plik właściwa sama wytrzasnąć.
	 * @return String - ścieżka do pliku CSV
	 */
	private String selectionOfSource() {
		String lastPath = overlord.getLastPath();
		if(overlord.getWorkspace().getProject().getT_InvMatrix() == null) { //brak inwariantów
			FileFilter[] filters = new FileFilter[1];
			filters[0] = new ExtensionFileFilter(lang.getText("GUIO_csv001"),  new String[] { "CSV" });
			String selectedFile = Tools.selectFileDialog(lastPath, filters, lang.getText("GUIO_csv002"), lang.getText("GUIO_csv003"), "");
			
			if(selectedFile.isEmpty())
				return null;
			else
				return selectedFile;
		} else {
			//wybór: z sieci, czy wskazanie CSV
			Object[] options = {lang.getText("GUIO_csv004"), lang.getText("GUIO_csv004b"), lang.getText("GUIO_clusters009c")};
			int n = JOptionPane.showOptionDialog(null,
					lang.getText("LOGentry00031"),
					lang.getText("GUIO_inv001"), JOptionPane.YES_NO_OPTION,
					JOptionPane.INFORMATION_MESSAGE, null, options, options[0]);
			if (n == 0) {
				FileFilter[] filters = new FileFilter[1];
				filters[0] = new ExtensionFileFilter("CSV invariants file (.csv)",  new String[] { "CSV" });
				String selectedFile = Tools.selectFileDialog(lastPath, filters, lang.getText("GUIO_csv002"), lang.getText("GUIO_csv003"), "");
				
				if(selectedFile.isEmpty())
					return null;
				else
					return selectedFile;
			} else if(n == 1) {
				//generowanie CSV, uda się, jeśli inwarianty istnieją
				String CSVfilePath = overlord.getTmpPath() + "cluster.csv";
				int result = overlord.getWorkspace().getProject().saveInvariantsToCSV(CSVfilePath, true, true);
				if(result == -1) {
					String msg = lang.getText("GUIO_inv002");
					JOptionPane.showMessageDialog(null, msg,lang.getText("GUIO_inv003"), JOptionPane.ERROR_MESSAGE);
					overlord.log(msg, "error", true);
					return null;
				}
				return CSVfilePath;
			} else {
				return null;
			}
		}
	}
	
	/**
	 * Metoda odpowiedzialna za wygenerowanie jednego klastrowania z inwariantami.
	 * @param clustersPath String - domyślna lokalizacja pliku CSV
	 * @param algorithm String - nazwa algorytmu klastrowania
	 * @param metric String - nazwa metryki dla powyższego
	 * @param howMany int - ile klastrów ma mieć klastrowanie
	 * @return String[5] - ścieżki do plików:
	 * 	resultFilePath_r; resultFilePath_MCT; resultFilePath_clusterCSV; cluster.pdf; dendrogram.pdf
	 */
	public String[] generateSingleClustering(String clustersPath, String algorithm, String metric, int howMany) {
		String filePath = clustersPath + "//cluster.csv";
		File csvFile = new File(filePath);
		if(!csvFile.exists()) { //jeśli nie ma pliku
			Object[] options = {lang.getText("GUIO_clusters015"), lang.getText("GUIO_clusters015b"),};
			int n = JOptionPane.showOptionDialog(null,
							lang.getText("GUIO_clusters016") + filePath+ lang.getText("GUIO_clusters017"),
							lang.getText("GUIO_clusters018"), JOptionPane.YES_NO_OPTION,
							JOptionPane.QUESTION_MESSAGE, null, options, options[0]);
			if (n == 0) {
				FileFilter[] filters = new FileFilter[1];
				filters[0] = new ExtensionFileFilter(".csv - Comma Separated Values", new String[] { "CSV" });
				filePath = Tools.selectFileDialog(clustersPath, filters, lang.getText("select"), lang.getText("GUIO_clusters019"), "");
				if(filePath.isEmpty())
					return null;
				
				csvFile = new File(filePath);
				if(!csvFile.exists())
					return null;
			} else { 
				return null;
			}
		}

		String msg = lang.getText("GUIO_clusters020") + filePath+ lang.getText("GUIO_clusters021");
		overlord.log(msg, "text", true);
		String resultFilePath_MCT;
		String resultFilePath_clusterCSV = filePath;
		try {
			overlord.log(lang.getText("GUIO_clusters022") + filePath, "text", true);
			Runner mctRunner = new Runner();
			mctRunner.activate(new String[] { filePath } ); //throwable
			
			resultFilePath_MCT = filePath + ".analysed.txt";
			
			
		} catch (Exception e) {
			msg = lang.getText("GUIO_clusters023") + filePath;
			overlord.log(msg, "text", true);
			JOptionPane.showMessageDialog(null, msg, lang.getText("critError"),JOptionPane.ERROR_MESSAGE);
			return null;
		}

		Rprotocols rp = new Rprotocols();
		String rPath = overlord.getSettingsManager().getValue("r_path");
		String csvFileName = csvFile.getName();
		String absolutePath = csvFile.getAbsolutePath();
		String pathOutput = absolutePath.substring(0,absolutePath.lastIndexOf(File.separator)) + "//";
		String resultFilePath_r;
		pathOutput = pathOutput.replace("\\", "/");
		try {
			if(metric.equals("pearson") || metric.equals("correlation")) {
				resultFilePath_r = rp.generateSingleClustering(rPath, pathOutput, csvFileName, 
						"scripts\\f_SingleCluster_Pearson.r", metric, algorithm, howMany);
			} else {
				resultFilePath_r = rp.generateSingleClustering(rPath, pathOutput, csvFileName, 
						"scripts\\f_SingleCluster.r", metric, algorithm, howMany);
			}
		} catch (Exception e) {
			overlord.log(lang.getText("LOGentry00032"), "error", true);
			overlord.log(lang.getText("LOGentry00032b") + csvFileName, "error", true);
			overlord.log(lang.getText("LOGentry00032c") + pathOutput, "error", true);
			overlord.log(lang.getText("LOGentry00032d") + algorithm, "error", true);
			overlord.log(lang.getText("LOGentry00032e") + metric, "error", true);
			overlord.log(lang.getText("LOGentry00032f") + howMany, "error", true);
			JOptionPane.showMessageDialog(null, lang.getText("GUIO_clusters024"), lang.getText("critError"), JOptionPane.ERROR_MESSAGE);
			return null;
		}
		String[] result = new String[5];
		result[0] = resultFilePath_clusterCSV;
		result[1] = resultFilePath_r;
		result[2] = resultFilePath_MCT;
		result[3] = clustersPath+"//"+algorithm+"_"+metric+"_clusters_ext_"+howMany+".pdf";
		result[4] = clustersPath+"//"+algorithm+"_"+metric+"_dendrogram_ext_"+howMany+".pdf";
		return result;
	}

	/**
	 * Metoda odpowiedzialna za wpisanie nowej wartości czasu/kroku w podoknie symulatora.
	 * @param XTPN (<b>boolean</b>) true, jeżeli mówimy o symulatorze XTPN.
	 * @param stepsValue (<b>long</b>) liczba kroków symulacji (aktualna).
	 * @param timeValue (<b>double</b>) aktualny czas od startu symulacji (XTPN).
	 */
	public void updateTimeStep(boolean XTPN, long stepsValue, double timeValue, double tau) {
		try {
			if (XTPN) {
				overlord.getSimulatorBox().getCurrentDockWindow().stepLabelXTPN.setText("" + stepsValue);
				overlord.getSimulatorBox().getCurrentDockWindow().timeLabelXTPN.setText(Tools.cutValueExt(timeValue, 2)
						+ " (" + Tools.cutValueExt(tau, 2) + ")");
			} else {
				overlord.getSimulatorBox().getCurrentDockWindow().timeStepLabelValue.setText("" + stepsValue);
			}
		} catch (Exception e) {
			overlord.log(lang.getText("LOGentry00033") + XTPN+ lang.getText("LOGentry00033b") + stepsValue + lang.getText("LOGentry00033c") + stepsValue + "."
					, "warning", true);
		}
	}
	
	public void markTransitions(int mode) {
		overlord.getWorkspace().getProject().resetNetColors();

		ArrayList<Transition> transitions = overlord.getWorkspace().getProject().getTransitions();
		if(mode == 0) { //TPN only
			for(Transition t : transitions) {
				if(t.timeExtension.isTPN()) {
					t.drawGraphBoxT.setColorWithNumber(true, Color.green, false, -1, true, "TPN");
				}
			}
		} else if(mode == 1) { //DPN
			for(Transition t : transitions) {
				if(t.timeExtension.isDPN()) {
					t.drawGraphBoxT.setColorWithNumber(true, Color.green, false, -1, true, "DPN");
				}
			}
		} else if(mode == 2) { //TPN i TPN
			for(Transition t : transitions) {
				if(t.timeExtension.isTPN() && !t.timeExtension.isDPN()) {
					t.drawGraphBoxT.setColorWithNumber(true, tpnNOTdpn, false, -1, true, "TPN");
				} else if(!t.timeExtension.isTPN() && t.timeExtension.isDPN()) {
					t.drawGraphBoxT.setColorWithNumber(true, dpnNOTtpn, false, -1, true, "DPN");
				} else if(t.timeExtension.isTPN() && t.timeExtension.isDPN()) {
					t.drawGraphBoxT.setColorWithNumber(true, tpnANDdpn, false, -1, true, "TPN / DPN");
				}
			}
		}
		overlord.getWorkspace().getProject().repaintAllGraphPanels();
	}
	
	
	public void fixArcsProblem() {
		ArrayList<Place> places = overlord.getWorkspace().getProject().getPlaces();
		ArrayList<Transition> transitions = overlord.getWorkspace().getProject().getTransitions();
		ArrayList<Arc> arcs = overlord.getWorkspace().getProject().getArcs();
		
		int arcSize = arcs.size();
		int arcCounter = 0;
		int ghosts = 0;
		
		for(Place p : places) { 
			for(ElementLocation el : p.getElementLocations()) {
				ArrayList<Arc> outArcs = el.getOutArcs();

				for(Arc a : outArcs) { //dla każdego łuku
					arcCounter++;
					if(!arcs.contains(a)) {
						ghosts++;
						int placeId = places.indexOf(p);
						int transId = transitions.indexOf((Transition)a.getEndNode());
						overlord.log(lang.getText("GUIO_fix001") + placeId+" -> t" + transId+ lang.getText("GUIO_fix002"), "error", true);
						removeArc(a, arcs);
					}
				}
			}
		}
		
		for(Transition t : transitions) { 
			for(ElementLocation el : t.getElementLocations()) {
				ArrayList<Arc> outArcs = el.getOutArcs();

				for(Arc a : outArcs) { //dla każdego łuku
					arcCounter++;
					if(!arcs.contains(a)) {
						ghosts++;
						
						int transId = transitions.indexOf(t);
						int placeId = places.indexOf((Place)a.getEndNode());
						overlord.log(lang.getText("GUIO_fix003") + transId+" -> p"+placeId + lang.getText("GUIO_fix002"), "error", true);
						removeArc(a, arcs);
					}
				}
			}
		}
		
		overlord.log(lang.getText("GUIO_fix004") + arcSize + lang.getText("GUIO_fix005") + arcCounter + lang.getText("GUIO_fix006") + ghosts, "text", true);
	}
	
	private void removeArc(Arc arc, ArrayList<Arc> arcs) {
		overlord.markNetChange();
		arc.unlinkElementLocations();
		arcs.remove(arc);
		if (arc.getPairedArc() != null) { // jeśli to read-arc, usuń też łuk sparowany
			Arc a = arc.getPairedArc();
			a.unlinkElementLocations();
			arcs.remove(a);
		}
	}
}
