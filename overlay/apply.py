from pathlib import Path
import shutil
import sys

root=Path(sys.argv[1])
overlay=Path(__file__).parent
java=root/"DroidFishApp/src/main/java/org/petero/droidfish"

def patch(path, before, after):
    s=path.read_text(encoding="utf-8")
    if s.count(before)!=1:
        raise RuntimeError(f"Expected exactly one match: {path}: {before[:80]}")
    path.write_text(s.replace(before,after,1),encoding="utf-8")

shutil.copyfile(overlay/"MentorGameReview.java",java/"MentorGameReview.java")
shutil.copyfile(overlay/"MentorPersonalStudy.java",java/"MentorPersonalStudy.java")
shutil.copyfile(overlay/"MentorLongitudinalProfile.java",java/"MentorLongitudinalProfile.java")
shutil.copyfile(overlay/"MentorSessionCoach.java",java/"MentorSessionCoach.java")
patch(java/"gamelogic/DroidChessController.java",
      "    /** Convert current game to PGN format. */",
      """    /** Immutable snapshot of the current variation for offline review. */
    public final synchronized Pair<Position, ArrayList<Move>> getMentorReviewHistory() {
        Pair<Position, ArrayList<Move>> h = game.getUCIHistory();
        ArrayList<Move> copy = new ArrayList<>();
        for (Move m : h.second) copy.add(new Move(m));
        return new Pair<>(new Position(h.first), copy);
    }

    /** Convert current game to PGN format. */""")
patch(java/"ChessMentor.java",
      "Runnable startAnalysis, PositionLoader loader) {",
      "Runnable startAnalysis, PositionLoader loader, Runnable review, Runnable reviewProfile, Runnable personalStudy, Runnable dialogue) {")
# Both exercise and normal menus.
p=java/"ChessMentor.java"
s=p.read_text(encoding="utf-8")
old='"Výuka aktuální pozice", "Můj výukový profil"}'
assert s.count(old)==2
p.write_text(s.replace(old,'"Výuka aktuální pozice", "Můj výukový profil", "Rozbor vlastní partie (Stockfish)", "Diagnostický profil", "Moje kritické pozice", "Adaptivní AI trenér"}'),encoding="utf-8")
patch(p,"            else new MentorStudy(activity).dashboard(activity,loader);",
      """            else if(selected==2) new MentorStudy(activity).dashboard(activity,loader);
            else if(selected==3) review.run();
            else if(selected==4) reviewProfile.run();
            else if(selected==5) personalStudy.run();
            else dialogue.run();""")
patch(p,"    private static void preview(Activity activity,", "    static void preview(Activity activity,")
patch(java/"DroidFish.java",
      """                } catch (ChessParseError e) {
                    DroidFishApp.toast(getParseErrString(e), Toast.LENGTH_SHORT);
                }
            });
            break;
        case NEW_GAME:""",
      """                } catch (ChessParseError e) {
                    DroidFishApp.toast(getParseErrString(e), Toast.LENGTH_SHORT);
                }
            }, () -> MentorGameReview.show(this, ctrl.getMentorReviewHistory(),
                    ctrl.getGameMode().getModeNr() != GameMode.PLAYER_BLACK),
               () -> MentorGameReview.profile(this),
               () -> MentorPersonalStudy.show(this),
               () -> MentorSessionCoach.show(this));
            break;
        case NEW_GAME:""")
gradle=root/"DroidFishApp/build.gradle"
patch(gradle,"versionCode 104","versionCode 108")
patch(gradle,'versionName "0.6"','versionName "1.0"')
tests=root/"DroidFishApp/src/test/java/org/petero/droidfish"
tests.mkdir(parents=True,exist_ok=True)
shutil.copyfile(overlay/"MentorGameReviewTest.java",tests/"MentorGameReviewTest.java")
shutil.copyfile(overlay/"MentorPersonalStudyTest.java",tests/"MentorPersonalStudyTest.java")
print("1.0 native overlay applied")
