/*
 * Copyright (c) 2026.  Roland T. Lichti <rlichti@kaiserpfalz-edv.de>
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Affero General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * ERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU Affero General Public License for more details.
 *
 * You should have received a copy of the GNU Affero General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 *
 * You may contact me via email rlichti@kaiserpfalz-edv.de or via mail
 *
 * Kaiserpfalz EDV-Service
 * Roland T. Lichti
 * Darmstädter Str. 12
 * 64625 Bensheim
 * GERMANY
 */

package de.paladinsinn.torg.codex;

import de.paladinsinn.drivethru.EnableDrivethruRPG;
import de.paladinsinn.security.EnableDrivethruRPGSecurity;
import de.paladinsinn.torg.codex.data.EnableTorgData;
import de.paladinsinn.torg.codex.operations.CommandLineJobRunner;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

@SpringBootApplication
@EnableDrivethruRPG
@EnableDrivethruRPGSecurity
@EnableTorgData
public class TorgCodexApplication {

  public static void main(String[] args) {
    if (CommandLineJobRunner.requested(args)) {
      System.exit(CommandLineJobRunner.run(CommandLineJobRunner.application(), args));
      return;
    }
    SpringApplication.run(TorgCodexApplication.class, args);
  }

}
